package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.DateSimulee;
import bourse.commun.EngagementTerme;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfluenceInfo;
import bourse.commun.InfoStrategie;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCours;
import bourse.commun.Sens;
import bourse.espace.EspaceService;
import bourse.espace.entrees.CompteRendu;
import bourse.espace.entrees.DemandeMiseAJour;
import bourse.espace.entrees.Influence;
import bourse.espace.entrees.InscriptionBanque;
import bourse.espace.entrees.OrdreBloc;
import bourse.espace.entrees.ResultatOrdre;
import bourse.espace.entrees.Top;
import bourse.porteur.strategie.Strategies;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Le marché : exécute les ordres (avec impact sur les cours) et diffuse les nouveaux cours
 * aux banques et aux observateurs distants.
 *
 * <p>Avec un espace de tuples ({@link #utiliserEspace}), la cotation est répartie entre
 * activités qui ne communiquent que par l'espace :</p>
 * <ol>
 *   <li>l'<b>horloge</b> du marché dépose un {@link Top} à chaque jour de bourse simulé ;</li>
 *   <li>le <b>gestionnaire de valeur</b> de chaque titre (une activité par titre) calcule sa
 *       nouvelle valeur par sa fonction paramétrique et dépose une {@link DemandeMiseAJour}
 *       pour chaque banque inscrite ;</li>
 *   <li>chaque <b>gestionnaire de banque</b> prend ses demandes, lit les {@link Influence}s
 *       des gros porteurs, met à jour les titres et tous ses clients, puis dépose un
 *       {@link CompteRendu} ;</li>
 *   <li>l'horloge attend les comptes rendus, puis enregistre et diffuse les cours.</li>
 * </ol>
 * <p>Les gros porteurs automatiques déposent leurs ordres ({@link OrdreBloc}) dans l'espace ;
 * l'<b>exécuteur</b> du marché les prend, les exécute et rend un {@link ResultatOrdre}.</p>
 *
 * <p>Sans espace, une tâche planifiée fait évoluer tous les titres (marche aléatoire interne).</p>
 */
public class Marche extends UnicastRemoteObject implements BourseService {

    private static final long serialVersionUID = 1L;

    /** Frais institutionnels des gros porteurs. */
    private static final double FRAIS_GROS_PORTEUR = 0.0005;
    /** Capital d'ouverture d'un compte de gros porteur, en euros. */
    public static final double CAPITAL_MIN = 100_000;
    public static final double CAPITAL_MAX = 100_000_000;
    /** Quantité maximale d'un ordre (évite tout dépassement de capacité dans les calculs). */
    static final long QUANTITE_MAX = 100_000_000;
    /** Interventions de gros porteurs conservées. */
    static final int INFLUENCES_MAX = 500;
    /** Numéros des ordres à terme, uniques pour tout le serveur. */
    private static final AtomicLong NUMERO_TERME = new AtomicLong();

    private final Map<String, Titre> titres = new LinkedHashMap<>();
    private final List<EcouteurMarche> ecouteurs = new CopyOnWriteArrayList<>();
    private final List<ObservateurCours> observateurs = new CopyOnWriteArrayList<>();
    private final Map<String, Compte> grosPorteurs = new ConcurrentHashMap<>();
    private final Sessions<Compte> sessionsGrosPorteurs = new Sessions<>();
    private final Limiteur tentatives = Limiteur.connexions();
    private final Limiteur creations = new Limiteur(3, java.time.Duration.ofMinutes(10),
            java.time.Duration.ofMinutes(10), java.time.Duration.ofHours(1), System::currentTimeMillis);

    private final ScheduledExecutorService cotation = Executors.newSingleThreadScheduledExecutor(
            r -> demon(r, "cotation"));
    /** Diffusion sur un fil dédié : un client distant lent ne bloque ni la cotation ni les ordres. */
    private final ExecutorService diffusion = Executors.newSingleThreadExecutor(r -> demon(r, "diffusion"));
    private final Random alea = new Random();
    private final List<Thread> activites = new CopyOnWriteArrayList<>();
    private volatile boolean arrete;

    private final long periodeMs;
    private final int pasParAn;
    private volatile long pas;
    private volatile Persistance persistance;
    private volatile EspaceService espace;
    private final Deque<InfluenceInfo> influences = new ArrayDeque<>();
    /** Dernière valeur calculée par le gestionnaire de valeur de chaque titre : {pas, valeur}. */
    private final Map<String, double[]> dernieresReferences = new ConcurrentHashMap<>();

    /**
     * @param periodeMs intervalle entre deux pas de cotation (un jour de bourse simulé)
     * @param pasParAn  nombre de pas formant une année (détachement des coupons)
     */
    public Marche(long periodeMs, int pasParAn) throws RemoteException {
        this(periodeMs, pasParAn, 0);
    }

    /** @param portExport port TCP de l'objet distant (0 : port libre au hasard) */
    public Marche(long periodeMs, int pasParAn, int portExport) throws RemoteException {
        super(portExport);
        this.periodeMs = periodeMs;
        this.pasParAn = pasParAn;
    }

    private static Thread demon(Runnable r, String nom) {
        Thread t = new Thread(r, nom);
        t.setDaemon(true);
        return t;
    }

    // ------------------------------------------------------------------ administration (locale)

    /** À appeler avant {@link #demarrer()}. Un titre sans fonction paramétrique reçoit une marche aléatoire. */
    public void ajouterTitre(Titre titre) {
        if (titre.fonction() == null) {
            titre.utiliserFonction(titre instanceof Obligation
                    ? new Fonctions.Retour(titre.reference(), 0.02, 0.00012)
                    : new Fonctions.Aleatoire(0, 0.002));
        }
        titres.put(titre.getCode(), titre);
    }

    /** Enregistre désormais cours, ordres et comptes de gros porteurs dans cette base. */
    public void utiliser(Persistance p) {
        persistance = p;
    }

    /** Répartit la cotation entre activités communiquant par cet espace (avant {@link #demarrer()}). */
    public void utiliserEspace(EspaceService e) {
        espace = e;
    }

    public EspaceService espace() {
        return espace;
    }

    /** Reprend l'horloge du marché là où la base l'avait laissée (avant {@link #demarrer()}). */
    void reprendreAuPas(long pas) {
        this.pas = pas;
        for (Titre t : titres.values()) {
            t.reprendreAuPas(pas);
        }
    }

    void ajouterGrosPorteurRestaure(Compte c) {
        grosPorteurs.put(c.getTitulaire(), c);
    }

    void restaurerInfluence(InfluenceInfo i) {
        synchronized (influences) {
            influences.addLast(i);
            while (influences.size() > INFLUENCES_MAX) {
                influences.removeFirst();
            }
        }
    }

    public void ajouterEcouteur(EcouteurMarche ecouteur) {
        ecouteurs.add(ecouteur);
    }

    public long periodeMs() {
        return periodeMs;
    }

    public void demarrer() {
        EspaceService e = espace;
        if (e == null) {
            cotation.scheduleAtFixedRate(this::pasDeCotation, periodeMs, periodeMs, TimeUnit.MILLISECONDS);
            return;
        }
        lancer("horloge", this::horloge);
        lancer("executeur-ordres", this::executeur);
        for (Titre t : titres.values()) {
            lancer("valeur-" + t.getCode(), () -> gestionnaireValeur(t));
        }
    }

    private void lancer(String nom, Runnable r) {
        Thread t = demon(r, nom);
        activites.add(t);
        t.start();
    }

    public void arreter() {
        arrete = true;
        cotation.shutdownNow();
        diffusion.shutdownNow();
        for (Thread t : activites) {
            t.interrupt();
        }
    }

    /** Pas de cotation courant. */
    public long pas() {
        return pas;
    }

    Titre titre(String code) {
        return titres.get(code);
    }

    List<Titre> titres() {
        return List.copyOf(titres.values());
    }

    Titre titreExistant(String code) throws BourseException {
        Titre t = code == null ? null : titres.get(code.toUpperCase());
        if (t == null) {
            throw new BourseException("Titre inconnu : " + code);
        }
        return t;
    }

    // ------------------------------------------------------------------ cotation autonome (sans espace)

    /** Pas de cotation complet, sans espace : tous les titres évoluent par leur marche aléatoire interne. */
    void pasDeCotation() {
        try {
            for (Titre t : titres.values()) {
                t.pasDeCotation(alea);
            }
            pas++;
            finDePas(pas);
        } catch (RuntimeException e) {
            // Une exception non rattrapée stopperait définitivement la tâche planifiée.
            System.err.println("[Marché] Erreur de cotation : " + e);
        }
    }

    /** Coupons, enregistrement des cours, nouvelles tentatives d'écriture, diffusion. */
    private void finDePas(long p) {
        if (pasParAn > 0 && p % pasParAn == 0) {
            detacherCoupons();
        }
        diffuser();
        Persistance base = persistance;
        if (base != null) {
            List<Persistance.EtatTitre> etats = new ArrayList<>();
            for (Titre t : titres.values()) {
                double[] e = t.etatPersistant();
                etats.add(new Persistance.EtatTitre(t.getCode(), e[0], e[1], e[2]));
            }
            base.coursCotes(p, etats);
            base.reessayer();
        }
    }

    // ------------------------------------------------------------------ activités réparties (espace)

    /** Horloge : un top par jour de bourse, puis attente des comptes rendus des banques. */
    private void horloge() {
        EspaceService e = espace;
        while (!arrete) {
            long debut = System.currentTimeMillis();
            try {
                long p = pas + 1;
                e.ecrire(new Top(p, debut), Math.max(3 * periodeMs, 10_000));
                pas = p;
                List<InscriptionBanque> banques = e.lireTout(new InscriptionBanque(), 100);
                for (InscriptionBanque b : banques) {
                    long reste = debut + Math.max(periodeMs, 500) - System.currentTimeMillis();
                    if (e.prendre(CompteRendu.gabarit(b.banque, p), Math.max(50, reste)) == null) {
                        System.out.printf("[Marché] %s n'a pas traité le jour %d à temps%n", b.banque, p);
                    }
                }
                // Titres qu'aucune banque n'a mis à jour (aucune banque inscrite) : le marché applique
                // lui-même la dernière valeur de leur gestionnaire.
                for (Titre t : titres.values()) {
                    if (t.dernierPas() < p) {
                        double[] ref = dernieresReferences.get(t.getCode());
                        if (ref == null || ref[0] != p || !t.coter(p, ref[1], alea)) {
                            t.pasDeCotation(alea);
                        }
                    }
                }
                finDePas(p);
            } catch (InterruptedException ex) {
                return;
            } catch (RemoteException | RuntimeException ex) {
                System.err.println("[Marché] Horloge : " + ex);
            }
            long attente = debut + periodeMs - System.currentTimeMillis();
            if (attente > 0) {
                try {
                    Thread.sleep(attente);
                } catch (InterruptedException ex) {
                    return;
                }
            }
        }
    }

    /**
     * Gestionnaire de valeur d'un titre : à chaque top, applique la fonction paramétrique du
     * titre et adresse une demande de mise à jour à chaque gestionnaire de banque.
     */
    private void gestionnaireValeur(Titre t) {
        EspaceService e = espace;
        Random hasard = new Random();
        double reference = t.reference();
        long attendu = pas + 1;
        while (!arrete) {
            try {
                Top top = e.lire(new Top(attendu), Math.max(5 * periodeMs, 5_000));
                if (top == null) {
                    attendu = pas + 1; // en retard ou horloge arrêtée : on se recale
                    continue;
                }
                FonctionValeur f = t.fonction();
                reference = f.suivante(reference, attendu, hasard);
                dernieresReferences.put(t.getCode(), new double[]{attendu, reference});
                long bail = Math.max(5 * periodeMs, 10_000);
                for (InscriptionBanque b : e.lireTout(new InscriptionBanque(), 100)) {
                    e.ecrire(new DemandeMiseAJour(b.banque, t.getCode(), attendu, reference, f.description()), bail);
                }
                attendu++;
            } catch (InterruptedException ex) {
                return;
            } catch (RemoteException | RuntimeException ex) {
                System.err.printf("[Marché] Gestionnaire de valeur %s : %s%n", t.getCode(), ex);
                attendu = pas + 1;
            }
        }
    }

    /** Exécuteur des ordres de bloc déposés dans l'espace par les gros porteurs. */
    private void executeur() {
        EspaceService e = espace;
        while (!arrete) {
            try {
                OrdreBloc o = e.prendre(new OrdreBloc(), 1_000);
                if (o == null) {
                    continue;
                }
                ResultatOrdre r = new ResultatOrdre(o.demande);
                try {
                    Compte c = sessionsGrosPorteurs.valider(o.jeton);
                    if (!c.getTitulaire().equals(o.porteur)) {
                        throw new BourseException("Session d'un autre gros porteur.");
                    }
                    ExecutionOrdre x = executerBloc(c, o.code, o.sens, o.quantite == null ? 0 : o.quantite);
                    r.execute = true;
                    r.prix = x.prixUnitaire();
                    r.coursAvant = x.coursAvant();
                    r.coursApres = x.coursApres();
                    r.message = "Exécuté";
                } catch (BourseException ex) {
                    r.execute = false;
                    r.message = ex.getMessage();
                }
                e.ecrire(r, 30_000);
            } catch (InterruptedException ex) {
                return;
            } catch (RemoteException | RuntimeException ex) {
                System.err.println("[Marché] Exécuteur : " + ex);
            }
        }
    }

    private void detacherCoupons() {
        for (Titre t : titres.values()) {
            if (t instanceof Obligation o) {
                System.out.printf("[Marché] Détachement du coupon %s (%.2f € par titre)%n", o.getCode(), o.coupon());
                for (Compte c : grosPorteurs.values()) {
                    synchronized (c) {
                        long q = c.quantiteTotale(o.getCode());
                        if (q > 0) {
                            c.crediter(Centimes.de(q * o.coupon()), "Coupon " + o.getCode() + " x" + q);
                            c.enregistrer();
                        }
                    }
                }
                for (EcouteurMarche e : ecouteurs) {
                    e.couponDetache(o);
                }
            }
        }
    }

    /** Diffuse un instantané des cours, de façon asynchrone. */
    void diffuser() {
        List<InfoTitre> instantane = listerTitres();
        try {
            diffusion.execute(() -> {
                for (EcouteurMarche e : ecouteurs) {
                    try {
                        e.coursMisAJour(instantane);
                    } catch (RuntimeException ex) {
                        System.err.println("[Marché] Écouteur en erreur : " + ex);
                    }
                }
                for (ObservateurCours o : observateurs) {
                    try {
                        o.coursMisAJour(instantane);
                    } catch (RemoteException ex) {
                        observateurs.remove(o);
                        System.out.println("[Marché] Observateur injoignable retiré.");
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException arrete) {
            // marché arrêté
        }
    }

    // ------------------------------------------------------------------ exécution des ordres

    /** Résultat d'un ordre : son exécution, et l'engagement créé s'il est à terme. */
    record Resultat(ExecutionOrdre execution, EngagementTerme engagement) {
    }

    /** Ordre au comptant (réglé immédiatement). */
    ExecutionOrdre passerOrdre(Compte compte, String nomPortefeuille, String code, Sens sens, long quantite,
                               double tauxFrais, double fraisMin, Double limite, String origine) throws BourseException {
        return executer(compte, nomPortefeuille, code, sens, quantite, tauxFrais, fraisMin, limite, origine, false)
                .execution();
    }

    /**
     * Exécute un ordre au marché pour le compte donné, de façon atomique pour ce compte :
     * vérification de la provision (découvert et achats à terme compris) ou des titres,
     * exécution sur le marché, frais, mise à jour des liquidités (ou création d'un
     * engagement à terme) et du portefeuille. Tous les montants sont en centimes ; le
     * contrôle des fonds se fait au prix définitif, avant que le cours ne bouge.
     *
     * @param fraisMin frais minimaux en euros
     * @param limite   prix unitaire à ne pas dépasser (achat) ou à atteindre (vente), null pour aucun
     * @param origine  préfixe du libellé de l'opération (« [Limite #3] »), null pour aucun
     * @param aTerme   vrai : règlement en espèces à la fin du mois simulé (option à terme)
     */
    Resultat executer(Compte compte, String nomPortefeuille, String code, Sens sens, long quantite,
                      double tauxFrais, double fraisMin, Double limite, String origine, boolean aTerme)
            throws BourseException {
        Titre titre = titreExistant(code);
        if (quantite <= 0 || quantite > QUANTITE_MAX) {
            throw new BourseException(String.format("La quantité doit être comprise entre 1 et %,d.", QUANTITE_MAX));
        }
        long fraisMinCentimes = Centimes.de(fraisMin);
        ExecutionOrdre exec;
        EngagementTerme engagement = null;
        synchronized (compte) {
            Portefeuille pf = compte.portefeuille(nomPortefeuille);
            if (sens == Sens.VENTE && pf.quantite(titre.getCode()) < quantite) {
                throw new BourseException(String.format("Titres insuffisants : %d %s dans « %s ».",
                        pf.quantite(titre.getCode()), titre.getCode(), pf.getNom()));
            }
            long[] montants = new long[2]; // {brut, frais} en centimes, fixés par la validation
            double[] r;
            try {
                r = titre.executer(sens, quantite, prix -> {
                    if (limite != null && (sens == Sens.ACHAT ? prix > limite + 1e-9 : prix < limite - 1e-9)) {
                        throw new Titre.ExecutionRefusee(String.format("Limite non atteinte : %.2f € contre %.2f € demandés.",
                                prix, limite));
                    }
                    long brut = Centimes.de(prix) * quantite;
                    long frais = Math.max(fraisMinCentimes, Math.round(brut * tauxFrais));
                    if (sens == Sens.ACHAT && brut + frais > compte.disponible()) {
                        throw new Titre.ExecutionRefusee(String.format(
                                "Fonds insuffisants : %.2f € nécessaires frais compris (prix moyen estimé %.2f €), %.2f € disponibles.",
                                Centimes.euros(brut + frais), prix, Centimes.euros(Math.max(0, compte.disponible()))));
                    }
                    montants[0] = brut;
                    montants[1] = sens == Sens.VENTE ? Math.min(frais, brut) : frais;
                });
            } catch (Titre.ExecutionRefusee e) {
                throw new BourseException(e.getMessage());
            }
            double prix = r[0];
            long brut = montants[0];
            long frais = montants[1];
            DateSimulee jour = calendrier();
            String echeance = aTerme ? " à terme, réglé fin " + jour.mois() : "";
            String libelle = String.format(java.util.Locale.FRANCE, "%s%s%s %d %s à %.2f € (%s)",
                    origine == null ? "" : origine + " ",
                    sens == Sens.ACHAT ? "Achat" : "Vente", echeance, quantite, titre.getCode(), prix, pf.getNom());
            if (sens == Sens.ACHAT) {
                if (aTerme) {
                    compte.noter(libelle);
                } else {
                    compte.debiter(brut + frais, libelle); // ne peut plus échouer : vérifié sous le verrou du titre
                }
                pf.ajouter(titre.getCode(), quantite, Centimes.euros(brut + frais) / quantite);
            } else {
                pf.retirer(titre.getCode(), quantite);
                if (aTerme) {
                    compte.noter(libelle);
                } else {
                    compte.crediter(brut - frais, libelle);
                }
            }
            exec = new ExecutionOrdre(titre.getCode(), sens, quantite, prix, Centimes.euros(frais), r[1], r[2]);
            if (aTerme) {
                long montant = sens == Sens.ACHAT ? -(brut + frais) : brut - frais;
                engagement = new EngagementTerme(NUMERO_TERME.incrementAndGet(), sens, titre.getCode(), quantite, prix,
                        Centimes.euros(frais), Centimes.euros(montant), pf.getNom(), LocalDateTime.now().withNano(0),
                        jour.libelle(), Calendrier.mois(jour.pas()).toString(), jour.mois());
                compte.ajouterEngagement(engagement);
            }
            compte.enregistrer(exec); // état du compte et journal de l'ordre, dans la même transaction
        }
        try {
            compte.attendreEnregistrement(); // l'ordre n'est confirmé qu'une fois écrit en base
        } finally {
            diffuser(); // le cours a bougé, que l'enregistrement ait réussi ou non
        }
        return new Resultat(exec, engagement);
    }

    /** Après rechargement : les nouveaux numéros d'ordres à terme suivent le plus grand déjà attribué. */
    static void reprendreNumerotationTerme(long dernier) {
        NUMERO_TERME.accumulateAndGet(dernier, Math::max);
    }

    /** Ordre massif d'un gros porteur (par RMI ou par l'espace) ; son influence est publiée. */
    private ExecutionOrdre executerBloc(Compte c, String code, Sens sens, long quantite) throws BourseException {
        if (sens == null) {
            throw new BourseException("Précisez le sens de l'ordre.");
        }
        ExecutionOrdre e = passerOrdre(c, Compte.PORTEFEUILLE_PRINCIPAL, code, sens, quantite, FRAIS_GROS_PORTEUR, 0,
                null, null);
        System.out.printf("[Marché] Gros porteur %s : %s %d %s, cours %.2f -> %.2f (%+.2f %%)%n",
                c.getTitulaire(), sens, quantite, e.code(), e.coursAvant(), e.coursApres(), e.impactPourcent());
        publierInfluence(c.getTitulaire(), e);
        return e;
    }

    private void publierInfluence(String porteur, ExecutionOrdre e) {
        long p = pas;
        InfluenceInfo info = new InfluenceInfo(p, Calendrier.simulee(p).libelle(), porteur, e.code(), e.sens(),
                e.quantite(), e.coursAvant(), e.coursApres());
        restaurerInfluence(info);
        Persistance base = persistance;
        if (base != null) {
            base.influenceEnregistree(info);
        }
        EspaceService es = espace;
        if (es != null) {
            try {
                es.ecrire(new Influence(p, porteur, e.code(), e.sens(), e.quantite(), e.coursAvant(), e.coursApres(),
                        System.currentTimeMillis()), Math.max(20 * periodeMs, 60_000));
            } catch (RemoteException | RuntimeException ex) {
                System.err.println("[Marché] Influence non publiée : " + ex);
            }
        }
    }

    // ------------------------------------------------------------------ service distant

    @Override
    public List<InfoTitre> listerTitres() {
        List<InfoTitre> res = new ArrayList<>();
        for (Titre t : titres.values()) {
            res.add(t.info());
        }
        return res;
    }

    @Override
    public Map<String, double[]> historiques() {
        Map<String, double[]> res = new LinkedHashMap<>();
        for (Titre t : titres.values()) {
            res.put(t.getCode(), t.historique());
        }
        return res;
    }

    @Override
    public InfoTitre consulterTitre(String code) throws BourseException {
        return titreExistant(code).info();
    }

    @Override
    public List<InfluenceInfo> influences() {
        synchronized (influences) {
            return List.copyOf(influences);
        }
    }

    @Override
    public List<InfoStrategie> strategies() {
        return Strategies.liste();
    }

    @Override
    public DateSimulee calendrier() {
        return Calendrier.simulee(pas);
    }

    @Override
    public String connecterGrosPorteur(String nom, String motDePasse, double capitalInitial) throws BourseException {
        String n = nom == null ? "" : nom.trim();
        if (n.length() < 2 || n.length() > 60) {
            throw new BourseException("Nom de gros porteur : 2 à 60 caractères.");
        }
        String cle = "porteur:" + n.toLowerCase();
        tentatives.verifier(cle);
        Compte compte = grosPorteurs.get(n);
        if (compte == null) {
            MotDePasse.verifierRobustesse(motDePasse);
            if (!Double.isFinite(capitalInitial) || capitalInitial < CAPITAL_MIN || capitalInitial > CAPITAL_MAX) {
                throw new BourseException(String.format(java.util.Locale.FRANCE,
                        "Capital initial : entre %,.0f € et %,.0f €.", CAPITAL_MIN, CAPITAL_MAX));
            }
            String hote = hoteDistant();
            if (hote != null) {
                creations.verifier("creation:" + hote);
            }
            boolean[] cree = new boolean[1];
            MotDePasse.Empreinte empreinte = MotDePasse.creer(motDePasse); // hachage hors de la table
            compte = grosPorteurs.computeIfAbsent(n, k -> {
                cree[0] = true;
                return nouveauGrosPorteur(k, empreinte, capitalInitial);
            });
            if (cree[0]) {
                if (hote != null) {
                    creations.echec("creation:" + hote); // compte les créations, pas des erreurs
                }
                compte.attendreEnregistrement();
                return sessionsGrosPorteurs.ouvrir(compte);
            }
        }
        MotDePasse.Empreinte acces;
        synchronized (compte) {
            acces = compte.acces();
        }
        if (acces == null) {
            // Compte créé par une ancienne version, sans mot de passe : la première connexion le protège.
            MotDePasse.verifierRobustesse(motDePasse);
            synchronized (compte) {
                if (!compte.aUnMotDePasse()) {
                    compte.definirMotDePasse(motDePasse);
                    System.out.printf("[Marché] Mot de passe défini pour le gros porteur « %s »%n", n);
                }
                acces = compte.acces();
            }
        }
        if (!acces.verifier(motDePasse)) { // hachage hors verrou : les ordres du compte ne sont pas bloqués
            tentatives.echec(cle);
            throw new BourseException("Nom ou mot de passe incorrect.");
        }
        tentatives.succes(cle);
        synchronized (compte) {
            compte.renforcerSiBesoin(motDePasse);
        }
        return sessionsGrosPorteurs.ouvrir(compte);
    }

    private Compte nouveauGrosPorteur(String nom, MotDePasse.Empreinte empreinte, double capital) {
        Compte c = new Compte(nom);
        synchronized (c) {
            c.restaurerAcces(empreinte);
            c.crediter(Centimes.de(capital), "Apport initial");
            Persistance p = persistance;
            if (p != null) {
                p.inscrire(c, Persistance.GROS_PORTEUR, Persistance.ETABLISSEMENT_MARCHE, nom);
            }
        }
        System.out.printf("[Marché] Nouveau gros porteur « %s » avec %.0f €%n", nom, capital);
        return c;
    }

    /**
     * Session d'un gros porteur automatique du serveur (sans mot de passe : appel local
     * seulement). Le compte est créé au premier démarrage, avec un mot de passe aléatoire
     * que personne ne connaît.
     */
    public String ouvrirSessionRobot(String nom, double capital) throws BourseException {
        Compte compte = grosPorteurs.computeIfAbsent(nom, k -> {
            byte[] octets = new byte[24];
            new SecureRandom().nextBytes(octets);
            return nouveauGrosPorteur(k, MotDePasse.creer(Base64.getEncoder().encodeToString(octets)), capital);
        });
        compte.attendreEnregistrement();
        return sessionsGrosPorteurs.ouvrir(compte);
    }

    private static String hoteDistant() {
        try {
            return java.rmi.server.RemoteServer.getClientHost();
        } catch (java.rmi.server.ServerNotActiveException e) {
            return null;
        }
    }

    private Compte compteGrosPorteurParJeton(String jeton) throws BourseException {
        return sessionsGrosPorteurs.valider(jeton);
    }

    @Override
    public ExecutionOrdre ordreGrosPorteur(String jeton, String code, Sens sens, long quantite)
            throws BourseException {
        return executerBloc(compteGrosPorteurParJeton(jeton), code, sens, quantite);
    }

    @Override
    public EtatCompte compteGrosPorteur(String jeton) throws BourseException {
        Compte c = compteGrosPorteurParJeton(jeton);
        synchronized (c) {
            return c.etat(this, "Marché (accès direct)");
        }
    }

    @Override
    public void abonner(ObservateurCours observateur) {
        observateurs.add(observateur);
    }

    @Override
    public void desabonner(ObservateurCours observateur) {
        observateurs.remove(observateur);
    }
}
