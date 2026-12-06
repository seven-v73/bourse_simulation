package bourse.serveur;

import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.Composante;
import bourse.commun.Composantes;
import bourse.commun.Consultation;
import bourse.commun.DateSimulee;
import bourse.commun.EngagementTerme;
import bourse.commun.EnregistrementEnAttente;
import bourse.commun.EtatCompte;
import bourse.commun.Evolution;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfluenceInfo;
import bourse.commun.InfoTitre;
import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;
import bourse.commun.ObservateurCompte;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;
import bourse.commun.ParametresGestion;
import bourse.commun.ProfilGestion;
import bourse.commun.ResumeCompte;
import bourse.commun.Sens;
import bourse.commun.SessionExpiree;
import bourse.commun.TypeOrdre;
import bourse.espace.Bail;
import bourse.espace.EspaceService;
import bourse.espace.entrees.CompteRendu;
import bourse.espace.entrees.DemandeMiseAJour;
import bourse.espace.entrees.Influence;
import bourse.espace.entrees.InscriptionBanque;
import bourse.espace.entrees.Top;
import bourse.protocole.EnTete;
import bourse.protocole.EnTeteReponse;
import bourse.protocole.Reponse;
import bourse.protocole.Requete;
import bourse.protocole.Statut;
import bourse.protocole.TraceRequete;
import bourse.protocole.TypeRequete;

import java.io.Serializable;
import java.rmi.RemoteException;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Banque : tient les comptes de ses clients, transmet leurs ordres au marché en
 * prélevant des frais de courtage, conserve leurs ordres conditionnels et à terme,
 * applique la gestion différenciée de chaque client (découvert, virement automatique),
 * surveille les comptes (alertes de découvert et d'inactivité) et pousse en temps réel
 * la valorisation des portefeuilles et les messages aux clients abonnés.
 *
 * <p><b>Protocole.</b> Toute opération d'un client est une {@link Requete} (en-tête et
 * corps) : les méthodes typées de {@link BanqueService} la construisent, l'interface web
 * aussi, et les postes distants peuvent l'envoyer telle quelle ({@link #traiter}). Les
 * requêtes sont déposées dans une file et traitées par les <b>activités de la banque</b>
 * (plusieurs fils) ; chaque requête est tracée dans un journal consultable par l'administration.</p>
 *
 * <p><b>Gestion.</b> Le <b>gestionnaire de la banque</b> (un fil) participe à l'espace de
 * tuples : à chaque jour de bourse, il prend les demandes de mise à jour des gestionnaires
 * de valeur, lit les interventions des gros porteurs, met à jour les titres et tous ses
 * clients (règlements à terme, alertes, virements automatiques), puis rend compte à l'horloge.</p>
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
    /** Nombre d'activités qui traitent les requêtes de la banque. */
    static final int ACTIVITES = 4;
    static final int JOURNAL_MAX = 300;
    /** Variation provoquée par un gros porteur au-delà de laquelle les détenteurs du titre sont prévenus (%). */
    static final double SEUIL_AVIS_GROS_PORTEUR = 2.0;

    private final String nom;
    private final transient Marche marche;
    private final double tauxCourtage;
    private final double fraisMinimum;
    private volatile double decouvertMax = 5_000;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final transient List<ResumeCompte> comptesClos = new CopyOnWriteArrayList<>();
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
    private volatile Reglages reglages = new Reglages();
    /** Banques joignables pour les virements (nom → banque), celle-ci comprise. */
    private volatile Map<String, Banque> reseau = Map.of();

    /** Requête en attente de traitement par une activité de la banque. */
    private record Tache(Requete requete, String adresse, CompletableFuture<Reponse> reponse) {
    }

    private final transient BlockingQueue<Tache> file = new LinkedBlockingQueue<>(10_000);
    private final transient Deque<TraceRequete> journal = new ArrayDeque<>();
    private final transient ExecutorService notifications;
    private final transient Map<Client, Map<String, Long>> derniersAvis = new ConcurrentHashMap<>();
    private final transient Random alea = new Random();
    private transient volatile Thread gestionnaire;
    private transient volatile boolean arrete;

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
        this.reseau = Map.of(nom, this);
        notifications = Executors.newSingleThreadExecutor(r -> demon(r, "banque-" + nom + "-messages"));
        for (int i = 1; i <= ACTIVITES; i++) {
            demon(this::activite, "banque-" + nom + "-" + i).start();
        }
        marche.ajouterEcouteur(this);
    }

    private static Thread demon(Runnable r, String nomFil) {
        Thread t = new Thread(r, nomFil);
        t.setDaemon(true);
        return t;
    }

    // ------------------------------------------------------------------ administration (locale)

    /** Enregistre désormais les comptes de cette banque dans la base. */
    public void utiliser(Persistance p) {
        persistance = p;
    }

    /** Règles de gestion partagées (N, M, seuil). */
    public void utiliser(Reglages r) {
        reglages = r;
    }

    /** Relie les banques entre elles pour les virements. */
    public static void relier(List<Banque> banques) {
        Map<String, Banque> m = new LinkedHashMap<>();
        for (Banque b : banques) {
            m.put(b.nom, b);
        }
        Map<String, Banque> fige = Collections.unmodifiableMap(m);
        for (Banque b : banques) {
            b.reseau = fige;
        }
    }

    /** Découvert maximal accordé par cette banque à ses clients. */
    public void accorderDecouvertMaximum(double montant) {
        decouvertMax = montant;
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

    void ajouterCompteClos(ResumeCompte r) {
        comptesClos.add(r);
    }

    /** Après rechargement : les nouveaux numéros d'ordres suivent le plus grand déjà attribué. */
    static void reprendreNumerotation(long dernier) {
        NUMERO_ORDRE.accumulateAndGet(dernier, Math::max);
    }

    /** Ouvre un compte client avec un dépôt initial (comptes de démonstration, inscriptions).
     *
     * @throws EnregistrementEnAttente si la base n'a pas pu enregistrer le compte : il est
     *                                 ouvert en mémoire et sera enregistré plus tard
     */
    public Client ouvrirCompte(String identifiant, String nomClient, String motDePasse, double depot)
            throws EnregistrementEnAttente {
        Client c = new Client(identifiant, nomClient, motDePasse);
        if (clients.putIfAbsent(identifiant, c) != null || estClos(identifiant)) {
            clients.remove(identifiant, c);
            throw new IllegalArgumentException("Identifiant déjà utilisé : " + identifiant);
        }
        synchronized (c) {
            c.crediter(Centimes.de(depot), "Dépôt initial");
            c.suivre(marche.pas());
            Persistance p = persistance;
            if (p != null) {
                p.inscrire(c, Persistance.CLIENT, nom, identifiant);
            }
        }
        c.attendreEnregistrement();
        return c;
    }

    private boolean estClos(String identifiant) {
        return comptesClos.stream().anyMatch(r -> r.identifiant().equals(identifiant));
    }

    /** Passe un ordre au marché pour un client (utilisé aussi pour les portefeuilles de démonstration). */
    public ExecutionOrdre ordre(Client c, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        return marche.passerOrdre(c, portefeuille, code, sens, quantite, tauxCourtage, fraisMinimum, null, null);
    }

    Client client(String identifiant) {
        return identifiant == null ? null : clients.get(identifiant.trim().toLowerCase(Locale.ROOT));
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

    // ------------------------------------------------------------------ protocole : file et activités

    @Override
    public Reponse traiter(Requete requete) {
        return soumettre(requete, hoteDistant()); // l'adresse vient de RMI, jamais du corps de la requête
    }

    /** Requête venant d'un composant local (interface web, simulation locale), avec l'adresse de l'appareil. */
    public Reponse traiterLocal(Requete requete, String adresse) {
        return soumettre(requete, adresse);
    }

    private Reponse soumettre(Requete r, String adresse) {
        if (r == null || r.entete() == null || r.entete().type() == null) {
            return new Reponse(new EnTeteReponse(Requete.VERSION, 0, Statut.REFUS, "Requête sans en-tête.",
                    System.currentTimeMillis(), 0), null);
        }
        if (Thread.currentThread().getName().startsWith("banque-" + nom + "-")) {
            return executer(r, adresse); // déjà dans une activité de la banque
        }
        CompletableFuture<Reponse> f = new CompletableFuture<>();
        if (!file.offer(new Tache(r, adresse, f))) {
            return reponse(r, Statut.ERREUR, "Banque surchargée : réessayez.", null, 0);
        }
        try {
            return f.get(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return reponse(r, Statut.ERREUR, "Requête interrompue.", null, 0);
        } catch (Exception e) {
            return reponse(r, Statut.ERREUR, "Pas de réponse de la banque.", null, 0);
        }
    }

    /** Activité de la banque : prend les requêtes dans la file et les traite. */
    private void activite() {
        while (!arrete) {
            try {
                Tache t = file.take();
                t.reponse().complete(executer(t.requete(), t.adresse()));
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                System.err.printf("[%s] Activité : %s%n", nom, e);
            }
        }
    }

    private Reponse executer(Requete r, String adresse) {
        long debut = System.nanoTime();
        Reponse rep;
        try {
            if (r.entete().version() != Requete.VERSION) {
                throw new BourseException("Version de protocole non prise en charge : " + r.entete().version());
            }
            rep = reponse(r, Statut.OK, null, distribuer(r, adresse), debut);
        } catch (SessionExpiree e) {
            rep = reponse(r, Statut.SESSION_EXPIREE, e.getMessage(), null, debut);
        } catch (EnregistrementEnAttente e) {
            rep = reponse(r, Statut.NON_ENREGISTREE, e.getMessage(), null, debut);
        } catch (BourseException | Requete.ErreurProtocole e) {
            rep = reponse(r, Statut.REFUS, e.getMessage(), null, debut);
        } catch (RuntimeException e) {
            System.err.printf("[%s] Erreur sur %s : %s%n", nom, r.entete(), e);
            rep = reponse(r, Statut.ERREUR, "Erreur interne de la banque.", null, debut);
        }
        tracer(r, rep);
        return rep;
    }

    private static Reponse reponse(Requete r, Statut statut, String message, Serializable contenu, long debutNs) {
        long duree = debutNs == 0 ? 0 : (System.nanoTime() - debutNs) / 1_000;
        return new Reponse(new EnTeteReponse(Requete.VERSION, r.entete().numero(), statut, message,
                System.currentTimeMillis(), duree), contenu);
    }

    private void tracer(Requete r, Reponse rep) {
        EnTete e = r.entete();
        EnTete masque = new EnTete(e.version(), e.type(), e.numero(), e.emetteur(), e.jeton() == null ? null : "•••",
                e.horodatage());
        TraceRequete t = new TraceRequete(nom, masque, rep.entete().statut(), rep.entete().message(),
                rep.entete().dureeMicros());
        synchronized (journal) {
            journal.addFirst(t);
            while (journal.size() > JOURNAL_MAX) {
                journal.removeLast();
            }
        }
    }

    /** Dernières requêtes traitées, les plus récentes d'abord. */
    List<TraceRequete> journal() {
        synchronized (journal) {
            return List.copyOf(journal);
        }
    }

    /** Aiguillage d'une requête vers l'opération correspondante. */
    private Serializable distribuer(Requete r, String adresse) throws BourseException, Requete.ErreurProtocole {
        TypeRequete type = r.entete().type();
        String jeton = r.entete().jeton();
        if (type.authentifiee() && jeton == null) {
            throw new SessionExpiree("Session expirée ou invalide : reconnectez-vous.");
        }
        return switch (type) {
            case CONNEXION -> opConnecter(r.texte("identifiant"), r.texte("motDePasse"), adresse);
            case OUVERTURE -> opInscrire(r.texte("identifiant"), r.texte("nom"), r.texte("motDePasse"), adresse);
            case DECONNEXION -> {
                opDeconnecter(jeton);
                yield null;
            }
            case CONSULTATION -> opConsulter(jeton);
            case ETAT -> opEtat(jeton);
            case DERNIERES_OPERATIONS -> (Serializable) opDernieres(jeton);
            case HISTORIQUE -> (Serializable) opHistorique(jeton);
            case DEPOT -> {
                opDeposer(jeton, r.nombre("montant"));
                yield null;
            }
            case RETRAIT -> {
                opRetirer(jeton, r.nombre("montant"));
                yield null;
            }
            case VIREMENT -> {
                opVirer(jeton, r.texte("banque"), r.texte("identifiant"), r.nombre("montant"), r.texte("motif"));
                yield null;
            }
            case CLOTURE -> {
                opCloturer(jeton, r.texte("motDePasse"));
                yield null;
            }
            case CREER_PORTEFEUILLE -> {
                opCreerPortefeuille(jeton, r.texte("nom"));
                yield null;
            }
            case ACHAT -> opOrdre(jeton, r.texte("portefeuille"), r.texte("code"), Sens.ACHAT, r.entier("quantite"));
            case VENTE -> opOrdre(jeton, r.texte("portefeuille"), r.texte("code"), Sens.VENTE, r.entier("quantite"));
            case ORDRE_A_TERME -> opOrdreATerme(jeton, r.texte("portefeuille"), r.texte("code"),
                    r.enumere("sens", Sens.class), r.entier("quantite"));
            case ORDRE_CONDITIONNEL -> opPlacerOrdre(jeton, r.texte("portefeuille"), r.texte("code"),
                    r.enumere("sens", Sens.class), r.entier("quantite"), r.enumere("typeOrdre", TypeOrdre.class),
                    r.nombre("prix"));
            case ANNULER_ORDRE -> {
                opAnnulerOrdre(jeton, r.entier("id"));
                yield null;
            }
            case PROFIL -> opProfil(jeton);
            case MODIFIER_PROFIL -> {
                if (!(r.get("profil") instanceof ProfilGestion p)) {
                    throw new Requete.ErreurProtocole("Paramètre « profil » manquant.");
                }
                opDefinirProfil(jeton, p);
                yield null;
            }
            case MESSAGES -> (Serializable) opMessages(jeton);
            case MESSAGES_LUS -> {
                opMarquerLus(jeton);
                yield null;
            }
            case EVOLUTION -> opEvolution(jeton);
            case COMPOSANTES -> opComposantes(jeton);
            case COURS -> (Serializable) marche.listerTitres();
        };
    }

    /** Envoie une requête typée et rend son contenu, ou lève l'erreur correspondant au statut. */
    private <T> T demander(Requete.Constructeur c, String adresse) throws BourseException {
        return soumettre(c.fin(), adresse).contenuOuErreur();
    }

    private <T> T demander(Requete.Constructeur c) throws BourseException {
        return demander(c, hoteDistant());
    }

    private static String emetteur() {
        String hote = hoteDistant();
        return hote == null ? "local" : "poste " + hote;
    }

    private static Requete.Constructeur requete(TypeRequete type, String jeton) {
        return Requete.de(type, jeton, emetteur());
    }

    // ------------------------------------------------------------------ service distant (requêtes typées)

    @Override
    public String getNom() {
        return nom;
    }

    @Override
    public String conditions() {
        return String.format("%s — courtage %.2f %% (minimum %.2f €) par ordre, découvert jusqu'à %.0f €",
                nom, tauxCourtage * 100, fraisMinimum, decouvertMax);
    }

    @Override
    public String connecter(String identifiant, String motDePasse) throws BourseException {
        return demander(requete(TypeRequete.CONNEXION, null).avec("identifiant", identifiant).avec("motDePasse", motDePasse));
    }

    /**
     * Connexion avec l'adresse de l'appareil, pour freiner aussi les essais venant d'une
     * même machine sur plusieurs identifiants.
     *
     * @param adresse adresse IP de l'appareil (null si inconnue)
     */
    public String connecterDepuis(String identifiant, String motDePasse, String adresse) throws BourseException {
        return demander(Requete.de(TypeRequete.CONNEXION, null, "web " + adresse)
                .avec("identifiant", identifiant).avec("motDePasse", motDePasse), adresse);
    }

    @Override
    public String inscrire(String identifiant, String nomClient, String motDePasse) throws BourseException {
        return demander(requete(TypeRequete.OUVERTURE, null).avec("identifiant", identifiant).avec("nom", nomClient)
                .avec("motDePasse", motDePasse));
    }

    /** Ouverture de compte, limitée à quelques comptes par appareil et par période. */
    public String inscrireDepuis(String identifiant, String nomClient, String motDePasse, String adresse)
            throws BourseException {
        return demander(Requete.de(TypeRequete.OUVERTURE, null, "web " + adresse).avec("identifiant", identifiant)
                .avec("nom", nomClient).avec("motDePasse", motDePasse), adresse);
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
        try {
            demander(requete(TypeRequete.DECONNEXION, jeton));
        } catch (BourseException ignore) {
            // session déjà fermée
        }
    }

    @Override
    public EtatCompte consulterCompte(String jeton) throws BourseException {
        return demander(requete(TypeRequete.ETAT, jeton));
    }

    @Override
    public Consultation consulter(String jeton) throws BourseException {
        return demander(requete(TypeRequete.CONSULTATION, jeton));
    }

    @Override
    public List<Operation> dernieresOperations(String jeton) throws BourseException {
        return demander(requete(TypeRequete.DERNIERES_OPERATIONS, jeton));
    }

    @Override
    public List<Operation> historique(String jeton) throws BourseException {
        return demander(requete(TypeRequete.HISTORIQUE, jeton));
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
        demander(requete(TypeRequete.CREER_PORTEFEUILLE, jeton).avec("nom", nomPortefeuille));
    }

    @Override
    public ExecutionOrdre acheter(String jeton, String portefeuille, String code, long quantite) throws BourseException {
        return demander(requete(TypeRequete.ACHAT, jeton).avec("portefeuille", portefeuille).avec("code", code)
                .avec("quantite", quantite));
    }

    @Override
    public ExecutionOrdre vendre(String jeton, String portefeuille, String code, long quantite) throws BourseException {
        return demander(requete(TypeRequete.VENTE, jeton).avec("portefeuille", portefeuille).avec("code", code)
                .avec("quantite", quantite));
    }

    @Override
    public EngagementTerme ordreATerme(String jeton, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        return demander(requete(TypeRequete.ORDRE_A_TERME, jeton).avec("portefeuille", portefeuille).avec("code", code)
                .avec("sens", sens).avec("quantite", quantite));
    }

    @Override
    public OrdreEnAttente placerOrdre(String jeton, String portefeuille, String code, Sens sens, long quantite,
                                      TypeOrdre type, double prix) throws BourseException {
        return demander(requete(TypeRequete.ORDRE_CONDITIONNEL, jeton).avec("portefeuille", portefeuille)
                .avec("code", code).avec("sens", sens).avec("quantite", quantite).avec("typeOrdre", type)
                .avec("prix", prix));
    }

    @Override
    public void annulerOrdre(String jeton, long id) throws BourseException {
        demander(requete(TypeRequete.ANNULER_ORDRE, jeton).avec("id", id));
    }

    @Override
    public Evolution evolution(String jeton) throws BourseException {
        return demander(requete(TypeRequete.EVOLUTION, jeton));
    }

    @Override
    public void deposer(String jeton, double montant) throws BourseException {
        demander(requete(TypeRequete.DEPOT, jeton).avec("montant", montant));
    }

    @Override
    public void retirer(String jeton, double montant) throws BourseException {
        demander(requete(TypeRequete.RETRAIT, jeton).avec("montant", montant));
    }

    @Override
    public void virer(String jeton, String banque, String identifiant, double montant, String motif)
            throws BourseException {
        demander(requete(TypeRequete.VIREMENT, jeton).avec("banque", banque).avec("identifiant", identifiant)
                .avec("montant", montant).avec("motif", motif));
    }

    @Override
    public void cloturer(String jeton, String motDePasse) throws BourseException {
        demander(requete(TypeRequete.CLOTURE, jeton).avec("motDePasse", motDePasse));
    }

    @Override
    public List<String> banques() {
        return List.copyOf(reseau.keySet());
    }

    @Override
    public ProfilGestion profil(String jeton) throws BourseException {
        return demander(requete(TypeRequete.PROFIL, jeton));
    }

    @Override
    public void definirProfil(String jeton, ProfilGestion profil) throws BourseException {
        demander(requete(TypeRequete.MODIFIER_PROFIL, jeton).avec("profil", profil));
    }

    @Override
    public double decouvertMaximum() {
        return decouvertMax;
    }

    @Override
    public List<MessageClient> messages(String jeton) throws BourseException {
        return demander(requete(TypeRequete.MESSAGES, jeton));
    }

    @Override
    public void marquerMessagesLus(String jeton) throws BourseException {
        demander(requete(TypeRequete.MESSAGES_LUS, jeton));
    }

    @Override
    public Composantes composantes(String jeton) throws BourseException {
        return demander(requete(TypeRequete.COMPOSANTES, jeton));
    }

    @Override
    public DateSimulee calendrier() {
        return marche.calendrier();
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

    // ------------------------------------------------------------------ opérations (exécutées par les activités)

    private String opConnecter(String identifiant, String motDePasse, String adresse) throws BourseException {
        String id = identifiant == null ? "" : identifiant.trim().toLowerCase(Locale.ROOT);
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
            throw new BourseException(estClos(id) ? "Ce compte est clôturé." : "Identifiant ou mot de passe incorrect.");
        }
        tentativesParIdentifiant.succes(cleId);
        synchronized (c) {
            c.renforcerSiBesoin(motDePasse);
        }
        String jeton = sessions.ouvrir(c);
        System.out.printf("[%s] Connexion de %s%n", nom, c);
        return jeton;
    }

    private String opInscrire(String identifiant, String nomClient, String motDePasse, String adresse)
            throws BourseException {
        String id = identifiant == null ? "" : identifiant.trim().toLowerCase(Locale.ROOT);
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

    private void opDeconnecter(String jeton) {
        sessions.fermer(jeton);
        abonnes.values().forEach(l -> l.removeIf(a -> a.jeton().equals(jeton)));
    }

    private EtatCompte opEtat(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.etat(marche, nom);
        }
    }

    private Consultation opConsulter(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return new Consultation(c.etat(marche, nom), dernieres(c));
        }
    }

    private static List<Operation> dernieres(Compte c) {
        List<Operation> h = c.historique();
        List<Operation> res = new ArrayList<>(h.subList(Math.max(0, h.size() - 10), h.size()));
        Collections.reverse(res);
        return List.copyOf(res);
    }

    private List<Operation> opDernieres(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return dernieres(c);
        }
    }

    private List<Operation> opHistorique(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.historique();
        }
    }

    private void opCreerPortefeuille(String jeton, String nomPortefeuille) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            c.creerPortefeuille(nomPortefeuille == null ? null : nomPortefeuille.trim());
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    private ExecutionOrdre opOrdre(String jeton, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        Client c = session(jeton);
        ExecutionOrdre e = ordre(c, portefeuille, code, sens, quantite);
        System.out.printf("[%s] %s : %s %d %s à %.2f €%n", nom, c.getIdentifiant(), sens, quantite,
                e.code(), e.prixUnitaire());
        return e;
    }

    private EngagementTerme opOrdreATerme(String jeton, String portefeuille, String code, Sens sens, long quantite)
            throws BourseException {
        Client c = session(jeton);
        if (sens == null) {
            throw new BourseException("Précisez le sens de l'ordre.");
        }
        Marche.Resultat r = marche.executer(c, portefeuille, code, sens, quantite, tauxCourtage, fraisMinimum, null,
                null, true);
        System.out.printf("[%s] %s : ordre à terme #%d (%s)%n", nom, c.getIdentifiant(), r.engagement().id(),
                r.engagement().description());
        return r.engagement();
    }

    private OrdreEnAttente opPlacerOrdre(String jeton, String portefeuille, String code, Sens sens, long quantite,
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

    private void opAnnulerOrdre(String jeton, long id) throws BourseException {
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

    private Evolution opEvolution(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.evolution();
        }
    }

    private void opDeposer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        long centimes = Centimes.saisie(montant, Centimes.MOUVEMENT_MAX);
        synchronized (c) {
            c.crediter(centimes, "Dépôt");
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    private void opRetirer(String jeton, double montant) throws BourseException {
        Client c = session(jeton);
        long centimes = Centimes.saisie(montant, Centimes.MOUVEMENT_MAX);
        synchronized (c) {
            c.debiter(centimes, "Retrait");
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    /** Virement entre deux comptes clients, dans cette banque ou une autre du réseau. */
    private void opVirer(String jeton, String banqueDest, String identifiantDest, double montant, String motif)
            throws BourseException {
        Client source = session(jeton);
        Banque b = banqueDest == null || banqueDest.isBlank() ? this : reseau.get(banqueDest.trim());
        if (b == null) {
            throw new BourseException("Banque inconnue : " + banqueDest);
        }
        Client dest = b.client(identifiantDest);
        if (dest == null) {
            throw new BourseException("Aucun client « " + identifiantDest + " » chez " + b.nom + ".");
        }
        if (dest == source) {
            throw new BourseException("Choisissez un autre compte que le vôtre.");
        }
        long centimes = Centimes.saisie(montant, Centimes.MOUVEMENT_MAX);
        String m = motif == null || motif.isBlank() ? "" : " — " + (motif.length() > 80 ? motif.substring(0, 80) : motif.trim());
        boolean sourceDabord = (nom + "/" + source.getIdentifiant()).compareTo(b.nom + "/" + dest.getIdentifiant()) < 0;
        Client premier = sourceDabord ? source : dest;
        Client second = sourceDabord ? dest : source;
        MessageClient avis;
        synchronized (premier) {
            synchronized (second) {
                if (dest.clos()) {
                    throw new BourseException("Le compte destinataire est clôturé.");
                }
                source.debiter(centimes, String.format("Virement à %s (%s)%s", dest.getTitulaire(), b.nom, m));
                dest.crediter(centimes, String.format("Virement de %s (%s)%s", source.getTitulaire(), nom, m));
                avis = dest.ajouterMessage(NatureMessage.VIREMENT_RECU, "Virement reçu",
                        String.format(Locale.FRANCE, "%s (%s) vous a viré %,.2f €%s.", source.getTitulaire(), nom,
                                Centimes.euros(centimes), m), marche.calendrier());
                source.enregistrer();
                dest.enregistrer();
            }
        }
        source.attendreEnregistrement();
        dest.attendreEnregistrement();
        b.prevenir(dest, List.of(avis));
        System.out.printf("[%s] %s : virement de %.2f € vers %s/%s%n", nom, source.getIdentifiant(),
                Centimes.euros(centimes), b.nom, dest.getIdentifiant());
    }

    /** Clôture à la demande du titulaire. */
    private void opCloturer(String jeton, String motDePasse) throws BourseException {
        Client c = session(jeton);
        String cle = "client:" + c.getIdentifiant();
        tentativesParIdentifiant.verifier(cle);
        MotDePasse.Empreinte acces;
        synchronized (c) {
            acces = c.acces();
        }
        if (acces == null || !acces.verifier(motDePasse)) {
            tentativesParIdentifiant.echec(cle);
            throw new BourseException("Mot de passe incorrect : clôture refusée.");
        }
        MessageClient avis;
        synchronized (c) {
            if (!c.sansTitres()) {
                throw new BourseException("Vendez d'abord tous vos titres.");
            }
            if (c.aDesOrdres()) {
                throw new BourseException("Annulez d'abord vos ordres en attente.");
            }
            if (!c.engagements().isEmpty()) {
                throw new BourseException("Des ordres à terme restent à régler en fin de mois.");
            }
            if (c.liquidites() < 0) {
                throw new BourseException("Le compte est débiteur : régularisez-le avant de le clôturer.");
            }
            long solde = c.liquidites();
            if (solde > 0) {
                c.debiterForce(solde, "Clôture : solde restitué");
            }
            c.clore("à la demande du client (jour de bourse du " + marche.calendrier().libelle() + ")");
            avis = c.ajouterMessage(NatureMessage.CLOTURE, "Compte clôturé",
                    String.format(Locale.FRANCE, "Votre compte est clôturé ; %,.2f € vous ont été restitués.",
                            Centimes.euros(solde)), marche.calendrier());
            c.enregistrer();
        }
        c.attendreEnregistrement();
        retirerCompteClos(c, Centimes.euros(0));
        prevenir(c, List.of(avis));
        System.out.printf("[%s] Compte %s clôturé par son titulaire%n", nom, c.getIdentifiant());
    }

    private void retirerCompteClos(Client c, double soldeFinal) {
        clients.remove(c.getIdentifiant(), c);
        sessions.fermerTout(c);
        derniersAvis.remove(c);
        comptesClos.add(new ResumeCompte(nom, c.getIdentifiant(), c.getTitulaire(), soldeFinal, soldeFinal, 0, 0, 0, -1,
                0, false, true, c.clotureLe().toLocalDate() + " — " + c.motifCloture()));
        notifications.execute(() -> abonnes.remove(c));
    }

    private ProfilGestion opProfil(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.profil();
        }
    }

    private void opDefinirProfil(String jeton, ProfilGestion p) throws BourseException {
        Client c = session(jeton);
        if (!Double.isFinite(p.decouvertAutorise()) || p.decouvertAutorise() < 0) {
            throw new BourseException("Découvert invalide.");
        }
        if (p.decouvertAutorise() > decouvertMax + 1e-9) {
            throw new BourseException(String.format(Locale.FRANCE, "%s accorde un découvert de %,.0f € au plus.", nom, decouvertMax));
        }
        if (p.virementAutomatique()) {
            if (!Double.isFinite(p.seuilBas()) || !Double.isFinite(p.montantCible()) || p.seuilBas() < 0
                    || p.montantCible() <= p.seuilBas() || p.montantCible() > Centimes.euros(Centimes.MOUVEMENT_MAX)) {
                throw new BourseException("Virement automatique : le montant visé doit être supérieur au seuil.");
            }
        }
        synchronized (c) {
            String source = c.portefeuille(p.portefeuilleSource()).getNom();
            long decouvert = Centimes.de(p.decouvertAutorise());
            if (c.liquidites() + decouvert < 0 && decouvert < c.decouvert()) {
                throw new BourseException("Le solde actuel dépasse ce découvert : régularisez d'abord.");
            }
            long seuil = Centimes.de(Math.max(0, p.seuilBas()));
            long cible = Centimes.de(Math.max(0, p.montantCible()));
            c.definirProfil(decouvert, p.virementAutomatique(), seuil, Math.max(cible, seuil + 1), source);
            c.noter(String.format(Locale.FRANCE, "Gestion : découvert %,.0f €, virement automatique %s",
                    p.decouvertAutorise(), p.virementAutomatique()
                            ? String.format(Locale.FRANCE, "sous %,.0f € (vers %,.0f €, depuis « %s »)", p.seuilBas(),
                            p.montantCible(), source) : "désactivé"));
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    private List<MessageClient> opMessages(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            return c.messages();
        }
    }

    private void opMarquerLus(String jeton) throws BourseException {
        Client c = session(jeton);
        synchronized (c) {
            c.marquerMessagesLus();
            c.enregistrer();
        }
        c.attendreEnregistrement();
    }

    private Composantes opComposantes(String jeton) throws BourseException {
        Client c = session(jeton);
        Map<String, Map<String, Long>> lignes = new LinkedHashMap<>(); // portefeuille → code → quantité
        synchronized (c) {
            for (Portefeuille p : c.portefeuilles().values()) {
                lignes.put(p.getNom(), p.quantites());
            }
        }
        long pasFin = marche.pas();
        List<Composante> res = new ArrayList<>();
        java.util.Set<String> codes = new java.util.HashSet<>();
        lignes.forEach((pf, quantites) -> quantites.forEach((code, q) -> {
            Titre t = marche.titre(code);
            if (t == null) {
                return;
            }
            double[] h = t.historiqueParPas();
            if (t.dernierPas() < pasFin) { // le titre n'a pas encore reçu le cours du pas en cours
                h = java.util.Arrays.copyOf(h, h.length + 1);
                h[h.length - 1] = t.getCours();
            }
            res.add(new Composante(pf, code, t.getLibelle(), t.type(), q, h));
            codes.add(code);
        }));
        List<InfluenceInfo> influences = marche.influences().stream()
                .filter(i -> codes.contains(i.code()) && i.pas() > pasFin - 300).toList();
        return new Composantes(pasFin, res, influences);
    }

    // ------------------------------------------------------------------ gestionnaire de la banque (espace)

    /** Démarre le gestionnaire de la banque, participant de l'espace de tuples. */
    public void demarrerGestionnaire(EspaceService espace) {
        Thread t = demon(() -> gestionnaire(espace), "gestionnaire-" + nom);
        gestionnaire = t;
        t.start();
    }

    public void arreter() {
        arrete = true;
        Thread t = gestionnaire;
        if (t != null) {
            t.interrupt();
        }
        notifications.shutdownNow();
    }

    private void gestionnaire(EspaceService e) {
        Bail inscription;
        try {
            inscription = e.ecrire(new InscriptionBanque(nom), EspaceService.POUR_TOUJOURS);
        } catch (RemoteException ex) {
            System.err.printf("[%s] Espace injoignable : %s%n", nom, ex);
            return;
        }
        long periode = marche.periodeMs();
        long attendu = marche.pas() + 1;
        try {
            while (!arrete) {
                try {
                    Top top = e.lire(new Top(attendu), Math.max(5 * periode, 5_000));
                    if (top == null) {
                        attendu = marche.pas() + 1;
                        continue;
                    }
                    long p = attendu;
                    long limite = System.currentTimeMillis() + Math.max(300, periode * 6 / 10);
                    int attendues = marche.titres().size();
                    int recues = 0;
                    while (recues < attendues) {
                        long reste = limite - System.currentTimeMillis();
                        DemandeMiseAJour d = e.prendre(DemandeMiseAJour.pour(nom, p), Math.max(1, reste));
                        if (d == null) {
                            break;
                        }
                        recues++;
                        Titre t = marche.titre(d.code);
                        if (t != null && d.reference != null) {
                            t.coter(p, d.reference, alea); // sans effet si une autre banque l'a déjà fait
                        }
                    }
                    List<Influence> influences = e.lireTout(Influence.duPas(p - 1), 500);
                    int[] bilan = traiterPas(p, influences);
                    e.ecrire(new CompteRendu(nom, p, recues, bilan[0], bilan[1]), Math.max(5 * periode, 10_000));
                    attendu = p + 1;
                } catch (InterruptedException ex) {
                    return;
                } catch (RemoteException | RuntimeException ex) {
                    System.err.printf("[%s] Gestionnaire : %s%n", nom, ex);
                    attendu = marche.pas() + 1;
                }
            }
        } finally {
            try {
                e.annuler(inscription.id());
            } catch (RemoteException ignore) {
                // espace arrêté
            }
        }
    }

    /**
     * Gestion des clients pour un jour de bourse : règlement des ordres à terme en fin de
     * mois, suivi du solde et de l'activité, alertes (découvert depuis N jours, liquidités
     * inactives depuis M jours), avis des mouvements dus aux gros porteurs et virements
     * automatiques.
     *
     * @return {clients traités, messages envoyés}
     */
    int[] traiterPas(long pas, List<Influence> influences) {
        ParametresGestion regles = reglages.parametres();
        DateSimulee jour = Calendrier.simulee(pas);
        Map<String, double[]> mouvements = mouvementsDesGrosPorteurs(influences);
        int messages = 0;
        int traites = 0;
        for (Client c : clients.values()) {
            List<MessageClient> nouveaux = new ArrayList<>();
            boolean virement;
            synchronized (c) {
                if (c.clos()) {
                    continue;
                }
                traites++;
                boolean change = false;
                if (jour.finDeMois()) {
                    change |= regler(c, Calendrier.mois(pas), jour, nouveaux);
                }
                change |= c.suivre(pas);
                if (c.joursDebiteur(pas) >= regles.joursDecouvertMax() && !c.alerteDecouvertEnvoyee()) {
                    c.alerteDecouvertEnvoyee(true);
                    nouveaux.add(c.ajouterMessage(NatureMessage.ALERTE_DECOUVERT, "Compte débiteur depuis "
                                    + c.joursDebiteur(pas) + " jours",
                            String.format(Locale.FRANCE, "Votre solde est de %,.2f € depuis %d jours de bourse. "
                                            + "Régularisez votre compte : passé ce délai, la banque peut le fermer.",
                                    Centimes.euros(c.liquidites()), c.joursDebiteur(pas)), jour));
                    change = true;
                }
                if (Centimes.euros(c.liquidites()) > regles.seuilInactivite()
                        && c.joursInactivite(pas) >= regles.joursInactivite() && !c.alerteInactiviteEnvoyee()) {
                    c.alerteInactiviteEnvoyee(true);
                    nouveaux.add(c.ajouterMessage(NatureMessage.ALERTE_INACTIVITE, "Liquidités inactives",
                            String.format(Locale.FRANCE, "%,.2f € dorment sur votre compte sans aucune opération "
                                            + "depuis %d jours de bourse : pensez à les placer.",
                                    Centimes.euros(c.liquidites()), c.joursInactivite(pas)), jour));
                    change = true;
                }
                change |= avisGrosPorteurs(c, mouvements, pas, jour, nouveaux);
                if (change) {
                    c.enregistrer();
                }
                virement = c.virementAutomatiqueNecessaire();
            }
            if (virement) {
                MessageClient m = virementAutomatique(c, jour);
                if (m != null) {
                    nouveaux.add(m);
                }
            }
            if (!nouveaux.isEmpty()) {
                messages += nouveaux.size();
                prevenir(c, nouveaux);
            }
        }
        return new int[]{traites, messages};
    }

    /** Règlement en espèces des ordres à terme échus (appel sous le verrou du compte). */
    private boolean regler(Compte c, java.time.YearMonth mois, DateSimulee jour, List<MessageClient> nouveaux) {
        List<EngagementTerme> echus = c.retirerEngagementsEchus(mois);
        if (echus.isEmpty()) {
            return false;
        }
        long total = 0;
        for (EngagementTerme e : echus) {
            long montant = Centimes.de(e.montant());
            String libelle = String.format(Locale.FRANCE, "Règlement à terme #%d : %s", e.id(), e.description());
            if (montant >= 0) {
                c.crediter(montant, libelle);
            } else {
                c.debiterForce(-montant, libelle);
            }
            total += montant;
        }
        nouveaux.add(c.ajouterMessage(NatureMessage.REGLEMENT_TERME, "Règlement des ordres à terme",
                String.format(Locale.FRANCE, "%d ordre%s à terme réglé%s en fin de mois (%s) : %+,.2f €. Solde : %,.2f €.",
                        echus.size(), echus.size() > 1 ? "s" : "", echus.size() > 1 ? "s" : "", jour.mois(),
                        Centimes.euros(total), Centimes.euros(c.liquidites())), jour));
        return true;
    }

    /** Variation cumulée provoquée par chaque gros porteur sur chaque titre : « code » → {variation %, porteurs...}. */
    private static Map<String, double[]> mouvementsDesGrosPorteurs(List<Influence> influences) {
        Map<String, double[]> res = new HashMap<>();
        for (Influence i : influences) {
            if (i.code == null || i.coursAvant == null || i.coursApres == null || i.coursAvant <= 0) {
                continue;
            }
            double facteur = i.coursApres / i.coursAvant;
            res.merge(i.code, new double[]{facteur}, (a, b) -> new double[]{a[0] * b[0]});
        }
        return res;
    }

    /** Prévient le client des mouvements forts provoqués par les gros porteurs sur ses titres. */
    private boolean avisGrosPorteurs(Client c, Map<String, double[]> mouvements, long pas, DateSimulee jour,
                                     List<MessageClient> nouveaux) {
        if (mouvements.isEmpty()) {
            return false;
        }
        boolean change = false;
        Map<String, Long> dejaAvises = derniersAvis.computeIfAbsent(c, k -> new ConcurrentHashMap<>());
        for (Map.Entry<String, double[]> m : mouvements.entrySet()) {
            double variation = (m.getValue()[0] - 1) * 100;
            long q = c.quantiteTotale(m.getKey());
            if (q <= 0 || Math.abs(variation) < SEUIL_AVIS_GROS_PORTEUR) {
                continue;
            }
            Long dernier = dejaAvises.get(m.getKey());
            if (dernier != null && pas - dernier < 10) {
                continue;
            }
            dejaAvises.put(m.getKey(), pas);
            Titre t = marche.titre(m.getKey());
            double valeur = t == null ? 0 : q * t.getCours();
            nouveaux.add(c.ajouterMessage(NatureMessage.GROS_PORTEUR, String.format(Locale.FRANCE, "%s %+.1f %% sous l'effet d'un gros porteur",
                            m.getKey(), variation),
                    String.format(Locale.FRANCE, "Des ordres massifs ont fait %s %s de %.1f %%. Votre ligne de %,d titres vaut %,.2f €.",
                            variation > 0 ? "monter" : "baisser", m.getKey(), Math.abs(variation), q, valeur), jour));
            change = true;
        }
        return change;
    }

    /**
     * Virement automatique du portefeuille vers le compte : vend des titres du portefeuille
     * source (les lignes les plus importantes d'abord) jusqu'à remonter au montant visé.
     */
    private MessageClient virementAutomatique(Client c, DateSimulee jour) {
        long besoin;
        String source;
        List<Map.Entry<String, Long>> lignes;
        synchronized (c) {
            if (!c.virementAutomatiqueNecessaire()) {
                return null;
            }
            besoin = c.cibleVirement() - c.liquidites();
            source = c.portefeuilleSource();
            Portefeuille pf = c.portefeuilles().get(source);
            if (pf == null || pf.positions().isEmpty()) {
                return null;
            }
            lignes = new ArrayList<>(pf.quantites().entrySet());
        }
        lignes.sort(Comparator.comparingDouble((Map.Entry<String, Long> l) -> {
            Titre t = marche.titre(l.getKey());
            return t == null ? 0 : -l.getValue() * t.getCours();
        }));
        StringBuilder vendus = new StringBuilder();
        long obtenu = 0;
        for (Map.Entry<String, Long> l : lignes) {
            if (obtenu >= besoin) {
                break;
            }
            Titre t = marche.titre(l.getKey());
            if (t == null) {
                continue;
            }
            double net = t.getCours() * (1 - tauxCourtage) * 0.995;
            long q = Math.min(l.getValue(), Math.max(1, (long) Math.ceil(Centimes.euros(besoin - obtenu) / Math.max(0.01, net))));
            try {
                ExecutionOrdre e = marche.passerOrdre(c, source, l.getKey(), Sens.VENTE, q, tauxCourtage, fraisMinimum,
                        null, "[Virement automatique]");
                obtenu += Centimes.de(e.montantNet());
                vendus.append(vendus.isEmpty() ? "" : ", ").append(q).append(' ').append(l.getKey());
            } catch (BourseException ex) {
                // titre refusé (enregistrement en attente...) : on passe au suivant
            }
        }
        if (obtenu == 0) {
            return null;
        }
        synchronized (c) {
            MessageClient m = c.ajouterMessage(NatureMessage.VIREMENT_AUTOMATIQUE, "Virement automatique",
                    String.format(Locale.FRANCE, "Vos liquidités étaient passées sous le seuil : %s vendus depuis « %s » "
                            + "pour %,.2f €. Solde : %,.2f €.", vendus, source, Centimes.euros(obtenu),
                            Centimes.euros(c.liquidites())), jour);
            c.enregistrer();
            System.out.printf("[%s] %s : virement automatique de %.2f € (%s)%n", nom, c.getIdentifiant(),
                    Centimes.euros(obtenu), vendus);
            return m;
        }
    }

    /** Pousse des messages aux postes connectés du client, hors de tout verrou. */
    void prevenir(Client c, List<MessageClient> messages) {
        List<Abonnement> liste = abonnes.get(c);
        if (liste == null || liste.isEmpty() || messages.isEmpty()) {
            return;
        }
        try {
            notifications.execute(() -> {
                for (Abonnement a : liste) {
                    for (MessageClient m : messages) {
                        try {
                            a.observateur().messageRecu(m);
                        } catch (RemoteException | RuntimeException e) {
                            liste.remove(a);
                            break;
                        }
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException arrete) {
            // banque arrêtée
        }
    }

    // ------------------------------------------------------------------ administration des comptes

    /** Comptes ouverts puis clôturés, pour l'administrateur. */
    List<ResumeCompte> resumes() {
        long pas = marche.pas();
        int n = reglages.parametres().joursDecouvertMax();
        List<ResumeCompte> res = new ArrayList<>();
        for (Client c : clients.values()) {
            synchronized (c) {
                EtatCompte e = c.etat(marche, nom);
                int positions = e.portefeuilles().stream().mapToInt(p -> p.positions().size()).sum();
                long jd = c.joursDebiteur(pas);
                res.add(new ResumeCompte(nom, c.getIdentifiant(), c.getTitulaire(), e.liquidites(), e.valeurTotale(),
                        e.decouvertAutorise(), positions, e.engagements().size(), jd, c.joursInactivite(pas),
                        jd >= n, false, null));
            }
        }
        res.sort(Comparator.comparing(ResumeCompte::identifiant));
        res.addAll(comptesClos);
        return res;
    }

    /** Ferme les comptes débiteurs depuis au moins N jours. */
    List<String> fermerComptesNegatifs() {
        long pas = marche.pas();
        int n = reglages.parametres().joursDecouvertMax();
        List<String> fermes = new ArrayList<>();
        for (Client c : List.copyOf(clients.values())) {
            boolean fermable;
            synchronized (c) {
                fermable = !c.clos() && c.joursDebiteur(pas) >= n;
            }
            if (fermable) {
                fermes.add(fermerAdministrativement(c));
            }
        }
        return fermes;
    }

    /** Ferme un compte précis, s'il est débiteur depuis au moins N jours. */
    String fermerCompte(String identifiant) throws BourseException {
        Client c = client(identifiant);
        if (c == null) {
            throw new BourseException("Compte inconnu chez " + nom + " : " + identifiant);
        }
        int n = reglages.parametres().joursDecouvertMax();
        long jours;
        synchronized (c) {
            jours = c.joursDebiteur(marche.pas());
        }
        if (jours < n) {
            throw new BourseException(jours < 0
                    ? "Ce compte n'est pas débiteur : seuls les comptes négatifs depuis " + n + " jours peuvent être fermés."
                    : "Ce compte n'est débiteur que depuis " + jours + " jours (fermeture possible à partir de " + n + ").");
        }
        return fermerAdministrativement(c);
    }

    /**
     * Fermeture administrative : ordres annulés, engagements à terme réglés, titres vendus
     * au marché, puis clôture avec le solde final (une dette reste due à la banque).
     */
    private String fermerAdministrativement(Client c) {
        long jours;
        Map<String, Map<String, Long>> lignes = new LinkedHashMap<>();
        synchronized (c) {
            jours = c.joursDebiteur(marche.pas());
            for (Portefeuille p : c.portefeuilles().values()) {
                lignes.put(p.getNom(), p.quantites());
            }
        }
        lignes.forEach((pf, quantites) -> quantites.forEach((code, q) -> {
            try {
                marche.passerOrdre(c, pf, code, Sens.VENTE, q, tauxCourtage, fraisMinimum, null, "[Fermeture]");
            } catch (BourseException ex) {
                System.err.printf("[%s] Fermeture de %s : vente de %s impossible (%s)%n", nom, c.getIdentifiant(), code,
                        ex.getMessage());
            }
        }));
        MessageClient avis;
        long solde;
        synchronized (c) {
            regler(c, java.time.YearMonth.from(java.time.LocalDate.MAX), marche.calendrier(), new ArrayList<>());
            solde = c.liquidites();
            c.clore(String.format(Locale.FRANCE, "fermé par la banque le %s, débiteur depuis %d jours (solde %,.2f €)",
                    marche.calendrier().libelle(), jours, Centimes.euros(solde)));
            avis = c.ajouterMessage(NatureMessage.CLOTURE, "Compte fermé par la banque",
                    String.format(Locale.FRANCE, "Votre compte, débiteur depuis %d jours de bourse, a été fermé. "
                            + "Solde final : %,.2f €.", jours, Centimes.euros(solde)), marche.calendrier());
            c.enregistrer();
        }
        try {
            c.attendreEnregistrement();
        } catch (EnregistrementEnAttente e) {
            System.err.printf("[%s] Fermeture de %s : %s%n", nom, c.getIdentifiant(), e.getMessage());
        }
        prevenir(c, List.of(avis));
        retirerCompteClos(c, Centimes.euros(solde));
        String resume = String.format(Locale.FRANCE, "%s/%s (%s) : débiteur depuis %d jours, solde final %,.2f €", nom,
                c.getIdentifiant(), c.getTitulaire(), jours, Centimes.euros(solde));
        System.out.println("[Administration] Compte fermé : " + resume);
        return resume;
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
        MessageClient avis = null;
        try {
            ExecutionOrdre e = marche.passerOrdre(c, o.portefeuille(), o.code(), o.sens(), o.quantite(),
                    tauxCourtage, fraisMinimum, o.type() == TypeOrdre.LIMITE ? o.prix() : null, origine);
            System.out.printf("[%s] %s : ordre #%d exécuté, %s %d %s à %.2f €%n", nom, c.getIdentifiant(), o.id(),
                    o.sens(), o.quantite(), o.code(), e.prixUnitaire());
            synchronized (c) {
                avis = c.ajouterMessage(NatureMessage.ORDRE, "Ordre #" + o.id() + " exécuté",
                        String.format(Locale.FRANCE, "%s : exécuté à %.2f €.", o.description(), e.prixUnitaire()),
                        marche.calendrier());
                c.enregistrer();
            }
        } catch (EnregistrementEnAttente ex) {
            // Exécuté, mais pas encore en base : le compte sera réécrit au prochain pas de cotation.
            System.out.printf("[%s] %s : ordre #%d exécuté, enregistrement en attente%n", nom, c.getIdentifiant(), o.id());
        } catch (BourseException ex) {
            synchronized (c) {
                if (ex.getMessage().startsWith("Limite non atteinte")) {
                    // Le cours a bougé entre la vérification et l'exécution : l'ordre reste en attente.
                    c.restaurerOrdre(o);
                } else {
                    c.noter("Ordre #" + o.id() + " annulé : " + ex.getMessage());
                    avis = c.ajouterMessage(NatureMessage.ORDRE, "Ordre #" + o.id() + " annulé",
                            o.description() + " : " + ex.getMessage(), marche.calendrier());
                    System.out.printf("[%s] %s : ordre #%d annulé (%s)%n", nom, c.getIdentifiant(), o.id(), ex.getMessage());
                }
                c.enregistrer();
            }
            try {
                c.attendreEnregistrement();
            } catch (EnregistrementEnAttente attente) {
                System.out.printf("[%s] %s : ordre #%d, enregistrement en attente%n", nom, c.getIdentifiant(), o.id());
            }
        }
        if (avis != null) {
            prevenir(c, List.of(avis));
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
