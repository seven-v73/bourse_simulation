package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCours;
import bourse.commun.Sens;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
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

/**
 * Le marché : cote les titres à intervalle régulier, exécute les ordres (avec impact
 * sur les cours) et diffuse les nouveaux cours aux banques et aux observateurs distants.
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

    private final Map<String, Titre> titres = new LinkedHashMap<>();
    private final List<EcouteurMarche> ecouteurs = new CopyOnWriteArrayList<>();
    private final List<ObservateurCours> observateurs = new CopyOnWriteArrayList<>();
    private final Map<String, Compte> grosPorteurs = new ConcurrentHashMap<>();
    private final Sessions<Compte> sessionsGrosPorteurs = new Sessions<>();
    private final Limiteur tentatives = Limiteur.connexions();

    private final ScheduledExecutorService cotation = Executors.newSingleThreadScheduledExecutor(
            r -> demon(r, "cotation"));
    /** Diffusion sur un fil dédié : un client distant lent ne bloque ni la cotation ni les ordres. */
    private final ExecutorService diffusion = Executors.newSingleThreadExecutor(r -> demon(r, "diffusion"));
    private final Random alea = new Random();

    private final long periodeMs;
    private final int pasParAn;
    private long pas;
    private volatile Persistance persistance;

    /**
     * @param periodeMs intervalle entre deux pas de cotation
     * @param pasParAn  nombre de pas formant une « année » simulée (détachement des coupons)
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

    /** À appeler avant {@link #demarrer()}. */
    public void ajouterTitre(Titre titre) {
        titres.put(titre.getCode(), titre);
    }

    /** Enregistre désormais cours, ordres et comptes de gros porteurs dans cette base. */
    public void utiliser(Persistance p) {
        persistance = p;
    }

    /** Reprend l'horloge du marché là où la base l'avait laissée (avant {@link #demarrer()}). */
    void reprendreAuPas(long pas) {
        this.pas = pas;
    }

    void ajouterGrosPorteurRestaure(Compte c) {
        grosPorteurs.put(c.getTitulaire(), c);
    }

    public void ajouterEcouteur(EcouteurMarche ecouteur) {
        ecouteurs.add(ecouteur);
    }

    public void demarrer() {
        cotation.scheduleAtFixedRate(this::pasDeCotation, periodeMs, periodeMs, TimeUnit.MILLISECONDS);
    }

    public void arreter() {
        cotation.shutdownNow();
        diffusion.shutdownNow();
    }

    Titre titre(String code) {
        return titres.get(code);
    }

    Titre titreExistant(String code) throws BourseException {
        Titre t = code == null ? null : titres.get(code.toUpperCase());
        if (t == null) {
            throw new BourseException("Titre inconnu : " + code);
        }
        return t;
    }

    void pasDeCotation() {
        try {
            for (Titre t : titres.values()) {
                t.pasDeCotation(alea);
            }
            pas++;
            if (pas % pasParAn == 0) {
                detacherCoupons();
            }
            diffuser();
            Persistance p = persistance;
            if (p != null) {
                List<Persistance.EtatTitre> etats = new ArrayList<>();
                for (Titre t : titres.values()) {
                    double[] e = t.etatPersistant();
                    etats.add(new Persistance.EtatTitre(t.getCode(), e[0], e[1], e[2]));
                }
                p.coursCotes(pas, etats);
            }
        } catch (RuntimeException e) {
            // Une exception non rattrapée stopperait définitivement la tâche planifiée.
            System.err.println("[Marché] Erreur de cotation : " + e);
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
    }

    /**
     * Exécute un ordre au marché pour le compte donné, de façon atomique pour ce compte :
     * vérification de la provision ou des titres, exécution sur le marché, frais,
     * mise à jour des liquidités et du portefeuille. Tous les montants sont en centimes ;
     * le contrôle des fonds se fait au prix définitif, avant que le cours ne bouge.
     *
     * @param fraisMin frais minimaux en euros
     * @param limite   prix unitaire à ne pas dépasser (achat) ou à atteindre (vente), null pour aucun
     * @param origine  préfixe du libellé de l'opération (« [Limite #3] »), null pour aucun
     */
    ExecutionOrdre passerOrdre(Compte compte, String nomPortefeuille, String code, Sens sens, long quantite,
                               double tauxFrais, double fraisMin, Double limite, String origine) throws BourseException {
        Titre titre = titreExistant(code);
        if (quantite <= 0 || quantite > QUANTITE_MAX) {
            throw new BourseException(String.format("La quantité doit être comprise entre 1 et %,d.", QUANTITE_MAX));
        }
        long fraisMinCentimes = Centimes.de(fraisMin);
        ExecutionOrdre exec;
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
                    if (sens == Sens.ACHAT && brut + frais > compte.liquidites()) {
                        throw new Titre.ExecutionRefusee(String.format(
                                "Fonds insuffisants : %.2f € nécessaires frais compris (prix moyen estimé %.2f €).",
                                Centimes.euros(brut + frais), prix));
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
            String libelle = String.format(java.util.Locale.FRANCE, "%s%s %d %s à %.2f € (%s)",
                    origine == null ? "" : origine + " ",
                    sens == Sens.ACHAT ? "Achat" : "Vente", quantite, titre.getCode(), prix, pf.getNom());
            if (sens == Sens.ACHAT) {
                compte.debiter(brut + frais, libelle); // ne peut plus échouer : vérifié sous le verrou du titre
                pf.ajouter(titre.getCode(), quantite, Centimes.euros(brut + frais) / quantite);
            } else {
                pf.retirer(titre.getCode(), quantite);
                compte.crediter(brut - frais, libelle);
            }
            exec = new ExecutionOrdre(titre.getCode(), sens, quantite, prix, Centimes.euros(frais), r[1], r[2]);
            compte.enregistrer();
            compte.enregistrerOrdre(exec);
        }
        compte.attendreEnregistrement(); // l'ordre n'est confirmé qu'une fois écrit en base
        diffuser();
        return exec;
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
            boolean[] cree = new boolean[1];
            compte = grosPorteurs.computeIfAbsent(n, k -> {
                Compte c = new Compte(k);
                synchronized (c) {
                    c.restaurerAcces(MotDePasse.creer(motDePasse));
                    c.crediter(Centimes.de(capitalInitial), "Apport initial");
                    Persistance p = persistance;
                    if (p != null) {
                        p.inscrire(c, Persistance.GROS_PORTEUR, Persistance.ETABLISSEMENT_MARCHE, k);
                    }
                }
                cree[0] = true;
                System.out.printf("[Marché] Nouveau gros porteur « %s » avec %.0f €%n", k, capitalInitial);
                return c;
            });
            if (cree[0]) {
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

    private Compte compteGrosPorteurParJeton(String jeton) throws BourseException {
        return sessionsGrosPorteurs.valider(jeton);
    }

    @Override
    public ExecutionOrdre ordreGrosPorteur(String jeton, String code, Sens sens, long quantite)
            throws BourseException {
        Compte c = compteGrosPorteurParJeton(jeton);
        ExecutionOrdre e = passerOrdre(c, Compte.PORTEFEUILLE_PRINCIPAL, code, sens, quantite, FRAIS_GROS_PORTEUR, 0,
                null, null);
        System.out.printf("[Marché] Gros porteur %s : %s %d %s, cours %.2f -> %.2f (%+.2f %%)%n",
                c.getTitulaire(), sens, quantite, e.code(), e.coursAvant(), e.coursApres(), e.impactPourcent());
        return e;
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
