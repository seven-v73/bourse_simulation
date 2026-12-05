package bourse.serveur;

import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCompte;
import bourse.commun.Operation;
import bourse.commun.Sens;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Banque : tient les comptes de ses clients, transmet leurs ordres au marché
 * en prélevant des frais de courtage, verse les coupons, et pousse en temps réel
 * la valorisation des portefeuilles aux clients abonnés.
 */
public class Banque extends UnicastRemoteObject implements BanqueService, EcouteurMarche {

    private static final long serialVersionUID = 1L;

    private final String nom;
    private final transient Marche marche;
    private final double tauxCourtage;
    private final double fraisMinimum;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final Map<String, Client> sessions = new ConcurrentHashMap<>();
    private final Map<Client, List<ObservateurCompte>> abonnes = new ConcurrentHashMap<>();

    /** Somme offerte à l'ouverture d'un compte en ligne (argent fictif). */
    public static final double DEPOT_BIENVENUE = 10_000;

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

    /** Ouvre un compte client avec un dépôt initial. */
    public Client ouvrirCompte(String identifiant, String nomClient, String motDePasse, double depot) {
        Client c = new Client(identifiant, nomClient, motDePasse);
        if (clients.putIfAbsent(identifiant, c) != null) {
            throw new IllegalArgumentException("Identifiant déjà utilisé : " + identifiant);
        }
        synchronized (c) {
            c.crediter(depot, "Dépôt initial");
            Persistance p = persistance;
            if (p != null) {
                p.inscrire(c, Persistance.CLIENT, nom, identifiant);
            }
        }
        return c;
    }

    /** Passe un ordre pour un client (utilisé aussi pour constituer les portefeuilles de démonstration). */
    public ExecutionOrdre ordre(Client c, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        return marche.passerOrdre(c, portefeuille, code, sens, quantite, tauxCourtage, fraisMinimum);
    }

    private Client session(String jeton) throws BourseException {
        Client c = jeton == null ? null : sessions.get(jeton);
        if (c == null) {
            throw new BourseException("Session invalide ou expirée : reconnectez-vous.");
        }
        return c;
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
        Client c = identifiant == null ? null : clients.get(identifiant);
        if (c == null || !c.verifierMotDePasse(motDePasse)) {
            throw new BourseException("Identifiant ou mot de passe incorrect.");
        }
        String jeton = UUID.randomUUID().toString();
        sessions.put(jeton, c);
        System.out.printf("[%s] Connexion de %s%n", nom, c);
        return jeton;
    }

    @Override
    public String inscrire(String identifiant, String nomClient, String motDePasse) throws BourseException {
        String id = identifiant == null ? "" : identifiant.trim().toLowerCase();
        if (!id.matches("[a-z0-9._-]{3,30}")) {
            throw new BourseException("Identifiant invalide : 3 à 30 caractères (lettres, chiffres, . _ -).");
        }
        if (nomClient == null || nomClient.isBlank() || nomClient.length() > 80) {
            throw new BourseException("Indiquez votre nom (80 caractères au plus).");
        }
        if (motDePasse == null || motDePasse.length() < 4) {
            throw new BourseException("Le mot de passe doit contenir au moins 4 caractères.");
        }
        try {
            ouvrirCompte(id, nomClient.trim(), motDePasse, DEPOT_BIENVENUE);
        } catch (IllegalArgumentException e) {
            throw new BourseException("Cet identifiant est déjà pris chez " + nom + ".");
        }
        System.out.printf("[%s] Nouveau compte : %s (%s)%n", nom, id, nomClient.trim());
        return connecter(id, motDePasse);
    }

    @Override
    public void deconnecter(String jeton) {
        if (jeton != null) {
            sessions.remove(jeton);
        }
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
            c.creerPortefeuille(nomPortefeuille);
            c.enregistrer();
        }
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
        if (quantite <= 0) {
            throw new BourseException("La quantité doit être positive.");
        }
        ExecutionOrdre e = ordre(c, portefeuille, code, sens, quantite);
        System.out.printf("[%s] %s : %s %d %s à %.4f €%n", nom, c.getIdentifiant(), sens, quantite,
                e.code(), e.prixUnitaire());
        return e;
    }

    @Override
    public void deposer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        if (montant <= 0) {
            throw new BourseException("Le montant doit être positif.");
        }
        synchronized (c) {
            c.crediter(montant, "Dépôt");
            c.enregistrer();
        }
    }

    @Override
    public void retirer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        if (montant <= 0) {
            throw new BourseException("Le montant doit être positif.");
        }
        synchronized (c) {
            c.debiter(montant, "Retrait");
            c.enregistrer();
        }
    }

    @Override
    public void abonner(String jeton, ObservateurCompte observateur) throws BourseException {
        Client c = session(jeton);
        abonnes.computeIfAbsent(c, k -> new CopyOnWriteArrayList<>()).add(observateur);
    }

    @Override
    public void desabonner(String jeton, ObservateurCompte observateur) {
        Client c = jeton == null ? null : sessions.get(jeton);
        if (c != null && abonnes.containsKey(c)) {
            abonnes.get(c).remove(observateur);
        }
    }

    // ------------------------------------------------------------------ événements du marché

    @Override
    public void coursMisAJour(List<InfoTitre> titres) {
        abonnes.forEach((client, observateurs) -> {
            if (observateurs.isEmpty()) {
                return;
            }
            EtatCompte etat;
            synchronized (client) {
                etat = client.etat(marche, nom);
            }
            for (ObservateurCompte o : observateurs) {
                try {
                    o.compteMisAJour(etat);
                } catch (RemoteException e) {
                    observateurs.remove(o);
                    System.out.printf("[%s] Abonné injoignable retiré (%s)%n", nom, client);
                }
            }
        });
    }

    @Override
    public void couponDetache(Obligation obligation) {
        for (Client c : clients.values()) {
            synchronized (c) {
                long q = c.quantiteTotale(obligation.getCode());
                if (q > 0) {
                    c.crediter(q * obligation.coupon(), "Coupon " + obligation.getCode() + " x" + q);
                    c.enregistrer();
                }
            }
        }
    }
}
