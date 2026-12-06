package bourse.serveur;

import bourse.commun.AdministrationService;
import bourse.commun.BourseException;
import bourse.commun.DateSimulee;
import bourse.commun.InfoRobot;
import bourse.commun.ParametresGestion;
import bourse.commun.ResumeCompte;
import bourse.espace.EspaceService;
import bourse.porteur.ActiviteGrosPorteur;
import bourse.protocole.TraceRequete;

import java.rmi.RemoteException;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.rmi.server.UnicastRemoteObject;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Administration de la base des comptes (toutes banques) : opérations réservées à
 * l'administrateur, protégées par un mot de passe et une session.
 */
public class Administration extends UnicastRemoteObject implements AdministrationService {

    private static final long serialVersionUID = 1L;
    private static final String ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

    private final transient List<Banque> banques;
    private final transient Marche marche;
    private final transient Reglages reglages;
    private final transient List<ActiviteGrosPorteur> robots;
    private final transient MotDePasse.Empreinte acces;
    private final transient Sessions<String> sessions = new Sessions<>();
    private final transient Limiteur tentatives = Limiteur.connexions();

    /**
     * @param motDePasse mot de passe de l'administrateur
     * @param portExport port TCP de l'objet distant (0 : port libre)
     */
    public Administration(List<Banque> banques, Marche marche, Reglages reglages, List<ActiviteGrosPorteur> robots,
                          String motDePasse, int portExport) throws RemoteException {
        super(portExport);
        this.banques = List.copyOf(banques);
        this.marche = marche;
        this.reglages = reglages;
        this.robots = robots;
        this.acces = MotDePasse.creer(motDePasse);
    }

    /** Mot de passe aléatoire lisible (10 caractères), quand aucun n'est configuré. */
    public static String motDePasseAleatoire() {
        SecureRandom alea = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append(ALPHABET.charAt(alea.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private void verifier(String jeton) throws BourseException {
        sessions.valider(jeton);
    }

    @Override
    public String connecter(String motDePasse) throws BourseException {
        return connecterDepuis(motDePasse, adresse());
    }

    /**
     * Connexion relayée par un composant local (interface web) : les tentatives sont
     * comptées par appareil d'origine, pas pour tout le serveur web à la fois.
     */
    public String connecterDepuis(String motDePasse, String adresse) throws BourseException {
        String cle = "admin:" + adresse;
        tentatives.verifier(cle);
        if (!acces.verifier(motDePasse)) {
            tentatives.echec(cle);
            throw new BourseException("Mot de passe administrateur incorrect.");
        }
        tentatives.succes(cle);
        System.out.println("[Administration] Connexion de l'administrateur (" + adresse + ")");
        return sessions.ouvrir("admin");
    }

    private static String adresse() {
        try {
            return RemoteServer.getClientHost();
        } catch (ServerNotActiveException e) {
            return "local";
        }
    }

    @Override
    public void deconnecter(String jeton) {
        sessions.fermer(jeton);
    }

    @Override
    public List<ResumeCompte> comptes(String jeton) throws BourseException {
        verifier(jeton);
        List<ResumeCompte> res = new ArrayList<>();
        for (Banque b : banques) {
            res.addAll(b.resumes());
        }
        res.sort(Comparator.comparing(ResumeCompte::clos).thenComparing(ResumeCompte::banque)
                .thenComparing(ResumeCompte::identifiant));
        return res;
    }

    @Override
    public List<String> fermerComptesNegatifs(String jeton) throws BourseException {
        verifier(jeton);
        List<String> res = new ArrayList<>();
        for (Banque b : banques) {
            res.addAll(b.fermerComptesNegatifs());
        }
        return res;
    }

    @Override
    public String fermerCompte(String jeton, String banque, String identifiant) throws BourseException {
        verifier(jeton);
        for (Banque b : banques) {
            if (b.getNom().equals(banque)) {
                return b.fermerCompte(identifiant);
            }
        }
        throw new BourseException("Banque inconnue : " + banque);
    }

    @Override
    public ParametresGestion parametres(String jeton) throws BourseException {
        verifier(jeton);
        return reglages.parametres();
    }

    @Override
    public void modifierParametres(String jeton, ParametresGestion parametres) throws BourseException {
        verifier(jeton);
        reglages.modifier(parametres);
        System.out.printf("[Administration] Règles : N = %d jours, M = %d jours, seuil %.0f €%n",
                parametres.joursDecouvertMax(), parametres.joursInactivite(), parametres.seuilInactivite());
    }

    @Override
    public List<InfoRobot> robots(String jeton) throws BourseException {
        verifier(jeton);
        return robots.stream().map(ActiviteGrosPorteur::info).toList();
    }

    @Override
    public void activerRobot(String jeton, String nom, boolean actif) throws BourseException {
        verifier(jeton);
        for (ActiviteGrosPorteur r : robots) {
            if (r.nom().equals(nom)) {
                r.activer(actif);
                return;
            }
        }
        throw new BourseException("Gros porteur automatique inconnu : " + nom);
    }

    @Override
    public List<TraceRequete> journal(String jeton) throws BourseException {
        verifier(jeton);
        List<TraceRequete> res = new ArrayList<>();
        for (Banque b : banques) {
            res.addAll(b.journal());
        }
        res.sort(Comparator.comparingLong((TraceRequete t) -> t.entete().horodatage()).reversed());
        return res.size() > Banque.JOURNAL_MAX ? List.copyOf(res.subList(0, Banque.JOURNAL_MAX)) : res;
    }

    @Override
    public Map<String, Integer> espace(String jeton) throws BourseException {
        verifier(jeton);
        EspaceService e = marche.espace();
        if (e == null) {
            return Map.of();
        }
        try {
            return e.contenu();
        } catch (RemoteException ex) {
            throw new BourseException("Espace injoignable : " + ex.getMessage());
        }
    }

    @Override
    public DateSimulee calendrier() {
        return marche.calendrier();
    }
}
