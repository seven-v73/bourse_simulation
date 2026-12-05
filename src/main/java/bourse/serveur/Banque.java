package bourse.serveur;

import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.Evolution;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCompte;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;
import bourse.commun.Sens;
import bourse.commun.TypeOrdre;

import java.rmi.RemoteException;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Banque : tient les comptes de ses clients, transmet leurs ordres au marché en
 * prélevant des frais de courtage, conserve leurs ordres conditionnels (à cours limité,
 * stop) jusqu'à leur déclenchement, verse les coupons, et pousse en temps réel la
 * valorisation des portefeuilles aux clients abonnés.
 *
 * <p>Sécurité : mots de passe PBKDF2, sessions expirant après 30 min d'inactivité,
 * essais de mot de passe freinés par identifiant et par adresse.</p>
 */
public class Banque extends UnicastRemoteObject implements BanqueService, EcouteurMarche {

    private static final long serialVersionUID = 1L;

    /** Somme offerte à l'ouverture d'un compte en ligne (argent fictif). */
    public static final double DEPOT_BIENVENUE = 10_000;
    /** Intervalle entre deux points de l'évolution de la valeur des comptes. */
    static final long INTERVALLE_EVOLUTION_MS = Long.getLong("cotalis.evolution.intervalleMs", 10_000);
    /** Numéros d'ordres conditionnels, uniques pour tout le serveur (toutes banques confondues). */
    private static final AtomicLong NUMERO_ORDRE = new AtomicLong();

    private final String nom;
    private final transient Marche marche;
    private final double tauxCourtage;
    private final double fraisMinimum;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final transient Sessions<Client> sessions = new Sessions<>();
    private final transient Limiteur tentativesParIdentifiant = Limiteur.connexions();
    private final transient Limiteur tentativesParAdresse = new Limiteur(20, Duration.ofMinutes(15),
            Duration.ofMinutes(1), Duration.ofMinutes(15), System::currentTimeMillis);
    private final transient Limiteur inscriptionsParAdresse = new Limiteur(5, Duration.ofMinutes(10),
            Duration.ofMinutes(10), Duration.ofHours(1), System::currentTimeMillis);

    /** Un flux en direct ouvert par une session : tant qu'il répond, la session reste active. */
    private record Abonnement(String jeton, ObservateurCompte observateur) {
    }

    private final Map<Client, List<Abonnement>> abonnes = new ConcurrentHashMap<>();
    private volatile long dernierEchantillon;
    private volatile Persistance persistance;

    public Banque(String nom, Marche marche, double tauxCourtage, double fraisMinimum) throws RemoteException {
        this(nom, marche, tauxCourtage, fraisMinimum, 0);
    }

    /** @param portExport port TCP de l'objet distant (0 : port libre au hasard) */
    public Banque(String nom, Marche marche, double tauxCourtage, double fraisMinimum, int portExport)
            throws RemoteException {
        super(portExport);
        this.nom = nom;
        this.marche = marche;
        this.tauxCourtage = tauxCourtage;
        this.fraisMinimum = fraisMinimum;
        marche.ajouterEcouteur(this);
    }

    // ------------------------------------------------------------------ administration (locale)

    /** Enregistre désormais les comptes de cette banque dans la base. */
    public void utiliser(Persistance p) {
        persistance = p;
    }

    public double getTauxCourtage() {
        return tauxCourtage;
    }

    public double getFraisMinimum() {
        return fraisMinimum;
    }

    void ajouterClientRestaure(Client c) {
        clients.put(c.getIdentifiant(), c);
    }

    /** Après rechargement : les nouveaux numéros d'ordres suivent le plus grand déjà attribué. */
    static void reprendreNumerotation(long dernier) {
        NUMERO_ORDRE.accumulateAndGet(dernier, Math::max);
    }

    /** Ouvre un compte client avec un dépôt initial (comptes de démonstration, inscriptions). */
    public Client ouvrirCompte(String identifiant, String nomClient, String motDePasse, double depot) {
        Client c = new Client(identifiant, nomClient, motDePasse);
        if (clients.putIfAbsent(identifiant, c) != null) {
            throw new IllegalArgumentException("Identifiant déjà utilisé : " + identifiant);
        }
        synchronized (c) {
            c.crediter(Centimes.de(depot), "Dépôt initial");
            Persistance p = persistance;
            if (p != null) {
                p.inscrire(c, Persistance.CLIENT, nom, identifiant);
            }
        }
        c.attendreEnregistrement();
        return c;
    }

    /** Passe un ordre au marché pour un client (utilisé aussi pour les portefeuilles de démonstration). */
    public ExecutionOrdre ordre(Client c, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        return marche.passerOrdre(c, portefeuille, code, sens, quantite, tauxCourtage, fraisMinimum, null, null);
    }

    private Client session(String jeton) throws BourseException {
        return sessions.valider(jeton);
    }

    /** Adresse du client RMI qui appelle (null pour un appel local, par exemple depuis l'interface web). */
    private static String hoteDistant() {
        try {
            return RemoteServer.getClientHost();
        } catch (ServerNotActiveException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ service distant

    @Override
    public String getNom() {
        return nom;
    }

    @Override
    public String conditions() {
        return String.format("%s — courtage %.2f %% (minimum %.2f €) par ordre", nom, tauxCourtage * 100, fraisMinimum);
    }

    @Override
    public String connecter(String identifiant, String motDePasse) throws BourseException {
        return connecterDepuis(identifiant, motDePasse, hoteDistant());
    }

    /**
     * Connexion avec l'adresse de l'appareil, pour freiner aussi les essais venant d'une
     * même machine sur plusieurs identifiants.
     *
     * @param adresse adresse IP de l'appareil (null si inconnue)
     */
    public String connecterDepuis(String identifiant, String motDePasse, String adresse) throws BourseException {
        String id = identifiant == null ? "" : identifiant.trim().toLowerCase();
        String cleId = "client:" + id;
        String cleIp = adresse == null ? null : "ip:" + adresse;
        tentativesParIdentifiant.verifier(cleId);
        if (cleIp != null) {
            tentativesParAdresse.verifier(cleIp);
        }
        Client c = clients.get(id);
        MotDePasse.Empreinte acces = MotDePasse.FACTICE; // identifiant inconnu : même temps de réponse
        if (c != null) {
            synchronized (c) {
                acces = c.acces();
            }
        }
        boolean valide = acces != null && acces.verifier(motDePasse) && c != null;
        if (!valide) {
            tentativesParIdentifiant.echec(cleId);
            if (cleIp != null) {
                tentativesParAdresse.echec(cleIp);
            }
            throw new BourseException("Identifiant ou mot de passe incorrect.");
        }
        tentativesParIdentifiant.succes(cleId);
        synchronized (c) {
            c.renforcerSiBesoin(motDePasse);
        }
        String jeton = sessions.ouvrir(c);
        System.out.printf("[%s] Connexion de %s%n", nom, c);
        return jeton;
    }

    @Override
    public String inscrire(String identifiant, String nomClient, String motDePasse) throws BourseException {
        return inscrireDepuis(identifiant, nomClient, motDePasse, hoteDistant());
    }

    /** Ouverture de compte, limitée à quelques comptes par appareil et par période. */
    public String inscrireDepuis(String identifiant, String nomClient, String motDePasse, String adresse)
            throws BourseException {
        String id = identifiant == null ? "" : identifiant.trim().toLowerCase();
        if (!id.matches("[a-z0-9._-]{3,30}")) {
            throw new BourseException("Identifiant invalide : 3 à 30 caractères (lettres, chiffres, . _ -).");
        }
        if (nomClient == null || nomClient.isBlank() || nomClient.length() > 80) {
            throw new BourseException("Indiquez votre nom (80 caractères au plus).");
        }
        MotDePasse.verifierRobustesse(motDePasse);
        String cleIp = adresse == null ? null : "inscription:" + adresse;
        if (cleIp != null) {
            inscriptionsParAdresse.verifier(cleIp);
        }
        try {
            ouvrirCompte(id, nomClient.trim(), motDePasse, DEPOT_BIENVENUE);
        } catch (IllegalArgumentException e) {
            throw new BourseException("Cet identifiant est déjà pris chez " + nom + ".");
        }
        if (cleIp != null) {
            inscriptionsParAdresse.echec(cleIp); // compte les ouvertures, pas des erreurs
        }
        System.out.printf("[%s] Nouveau compte : %s (%s)%n", nom, id, nomClient.trim());
        Client c = clients.get(id);
        String jeton = sessions.ouvrir(c);
        System.out.printf("[%s] Connexion de %s%n", nom, c);
        return jeton;
    }

    /** Vrai si le jeton désigne encore une session ouverte (sans la prolonger). */
    public boolean sessionActive(String jeton) {
        return sessions.consulter(jeton) != null;
    }

    @Override
    public void deconnecter(String jeton) {
        if (jeton == null) {
            return;
        }
        sessions.fermer(jeton);
        abonnes.values().forEach(l -> l.removeIf(a -> a.jeton().equals(jeton)));
    }

    @Override
    public EtatCompte consulterCompte(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.etat(marche, nom);
        }
    }

    @Override
    public List<Operation> historique(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.historique();
        }
    }

    @Override
    public List<InfoTitre> cours() {
        return marche.listerTitres();
    }

    @Override
    public Map<String, double[]> historiques() {
        return marche.historiques();
    }

    @Override
    public void creerPortefeuille(String jeton, String nomPortefeuille) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            c.creerPortefeuille(nomPortefeuille == null ? null : nomPortefeuille.trim());
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    @Override
    public ExecutionOrdre acheter(String jeton, String portefeuille, String code, long quantite)
            throws BourseException {
        return ordreClient(jeton, portefeuille, code, Sens.ACHAT, quantite);
    }

    @Override
    public ExecutionOrdre vendre(String jeton, String portefeuille, String code, long quantite)
            throws BourseException {
        return ordreClient(jeton, portefeuille, code, Sens.VENTE, quantite);
    }

    private ExecutionOrdre ordreClient(String jeton, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        Client c = session(jeton);
        ExecutionOrdre e = ordre(c, portefeuille, code, sens, quantite);
        System.out.printf("[%s] %s : %s %d %s à %.2f €%n", nom, c.getIdentifiant(), sens, quantite,
                e.code(), e.prixUnitaire());
        return e;
    }

    @Override
    public OrdreEnAttente placerOrdre(String jeton, String portefeuille, String code, Sens sens, long quantite,
                                      TypeOrdre type, double prix) throws BourseException {
        Client c = session(jeton);
        if (sens == null || type == null) {
            throw new BourseException("Précisez le sens et le type de l'ordre.");
        }
        Titre titre = marche.titreExistant(code);
        if (quantite <= 0 || quantite > Marche.QUANTITE_MAX) {
            throw new BourseException(String.format("La quantité doit être comprise entre 1 et %,d.", Marche.QUANTITE_MAX));
        }
        if (!Double.isFinite(prix) || prix < 0.01 || prix > 10_000_000) {
            throw new BourseException("Prix invalide : indiquez un prix positif, au centime.");
        }
        OrdreEnAttente o;
        synchronized (c) {
            Portefeuille pf = c.portefeuille(portefeuille);
            if (sens == Sens.VENTE && pf.quantite(titre.getCode()) < quantite) {
                throw new BourseException(String.format("Titres insuffisants : %d %s dans « %s ».",
                        pf.quantite(titre.getCode()), titre.getCode(), pf.getNom()));
            }
            o = new OrdreEnAttente(NUMERO_ORDRE.incrementAndGet(), type, sens, titre.getCode(), quantite,
                    Centimes.arrondi(prix), pf.getNom(), LocalDateTime.now().withNano(0));
            c.ajouterOrdre(o);
            c.enregistrer();
        }
        c.attendreEnregistrement();
        System.out.printf("[%s] %s : ordre #%d placé (%s)%n", nom, c.getIdentifiant(), o.id(), o.description());
        return o;
    }

    @Override
    public void annulerOrdre(String jeton, long id) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            OrdreEnAttente o = c.retirerOrdre(id);
            if (o == null) {
                throw new BourseException("Cet ordre n'est plus en attente (déjà exécuté ou annulé).");
            }
            c.noter("Ordre #" + id + " annulé : " + o.description());
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    @Override
    public Evolution evolution(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.evolution();
        }
    }

    @Override
    public void deposer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        long centimes = Centimes.saisie(montant, Centimes.MOUVEMENT_MAX);
        synchronized (c) {
            c.crediter(centimes, "Dépôt");
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    @Override
    public void retirer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        long centimes = Centimes.saisie(montant, Centimes.MOUVEMENT_MAX);
        synchronized (c) {
            c.debiter(centimes, "Retrait");
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    @Override
    public void abonner(String jeton, ObservateurCompte observateur) throws BourseException {
        Client c = session(jeton);
        abonnes.computeIfAbsent(c, k -> new CopyOnWriteArrayList<>()).add(new Abonnement(jeton, observateur));
    }

    @Override
    public void desabonner(String jeton, ObservateurCompte observateur) {
        abonnes.values().forEach(l -> l.removeIf(a -> a.observateur().equals(observateur)));
    }

    // ------------------------------------------------------------------ événements du marché

    @Override
    public void coursMisAJour(List<InfoTitre> titres) {
        verifierOrdres();
        long maintenant = System.currentTimeMillis();
        if (maintenant - dernierEchantillon >= INTERVALLE_EVOLUTION_MS) {
            dernierEchantillon = maintenant;
            echantillonner(maintenant);
        }
        abonnes.forEach((client, liste) -> {
            if (liste.isEmpty()) {
                return;
            }
            EtatCompte etat;
            synchronized (client) {
                etat = client.etat(marche, nom);
            }
            for (Abonnement a : liste) {
                if (sessions.toucher(a.jeton()) == null) {
                    liste.remove(a); // session fermée ou expirée : le flux s'arrête
                    continue;
                }
                try {
                    a.observateur().compteMisAJour(etat);
                } catch (RemoteException e) {
                    liste.remove(a);
                    System.out.printf("[%s] Abonné injoignable retiré (%s)%n", nom, client);
                }
            }
        });
    }

    /** Ajoute un point à l'évolution de la valeur de chaque compte, et l'enregistre. */
    void echantillonner(long instant) {
        List<Persistance.PointValeur> points = new ArrayList<>();
        for (Client c : clients.values()) {
            double valeur;
            synchronized (c) {
                valeur = c.etat(marche, nom).valeurTotale();
                c.echantillonner(instant, valeur);
            }
            points.add(new Persistance.PointValeur(c, instant, valeur));
        }
        Persistance p = persistance;
        if (p != null && !points.isEmpty()) {
            p.valeursEchantillonnees(points);
        }
    }

    /** Déclenche les ordres conditionnels dont la condition est remplie aux cours actuels. */
    void verifierOrdres() {
        for (Client c : clients.values()) {
            List<OrdreEnAttente> declenches = new ArrayList<>();
            synchronized (c) {
                if (!c.aDesOrdres()) {
                    continue;
                }
                for (OrdreEnAttente o : c.ordres()) {
                    if (declenche(o)) {
                        c.retirerOrdre(o.id());
                        declenches.add(o);
                    }
                }
            }
            for (OrdreEnAttente o : declenches) {
                executerOrdre(c, o);
            }
        }
    }

    private boolean declenche(OrdreEnAttente o) {
        Titre t = marche.titre(o.code());
        if (t == null) {
            return false;
        }
        return switch (o.type()) {
            case LIMITE -> {
                double prevu = Centimes.arrondi(t.prixExecutionPrevu(o.sens(), o.quantite()));
                yield o.sens() == Sens.ACHAT ? prevu <= o.prix() : prevu >= o.prix();
            }
            case STOP -> o.sens() == Sens.ACHAT ? t.getCours() >= o.prix() : t.getCours() <= o.prix();
        };
    }

    private void executerOrdre(Client c, OrdreEnAttente o) {
        String origine = "[" + o.type().libelle() + " #" + o.id() + "]";
        try {
            ExecutionOrdre e = marche.passerOrdre(c, o.portefeuille(), o.code(), o.sens(), o.quantite(),
                    tauxCourtage, fraisMinimum, o.type() == TypeOrdre.LIMITE ? o.prix() : null, origine);
            System.out.printf("[%s] %s : ordre #%d exécuté, %s %d %s à %.2f €%n", nom, c.getIdentifiant(), o.id(),
                    o.sens(), o.quantite(), o.code(), e.prixUnitaire());
        } catch (BourseException ex) {
            synchronized (c) {
                if (ex.getMessage().startsWith("Limite non atteinte")) {
                    // Le cours a bougé entre la vérification et l'exécution : l'ordre reste en attente.
                    c.restaurerOrdre(o);
                } else {
                    c.noter("Ordre #" + o.id() + " annulé : " + ex.getMessage());
                    System.out.printf("[%s] %s : ordre #%d annulé (%s)%n", nom, c.getIdentifiant(), o.id(), ex.getMessage());
                }
                c.enregistrer();
            }
            c.attendreEnregistrement();
        }
    }

    @Override
    public void couponDetache(Obligation obligation) {
        for (Client c : clients.values()) {
            synchronized (c) {
                long q = c.quantiteTotale(obligation.getCode());
                if (q > 0) {
                    c.crediter(Centimes.de(q * obligation.coupon()), "Coupon " + obligation.getCode() + " x" + q);
                    c.enregistrer();
                }
            }
        }
    }
}
