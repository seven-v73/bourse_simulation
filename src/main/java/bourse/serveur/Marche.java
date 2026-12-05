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
import java.util.UUID;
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

    private final Map<String, Titre> titres = new LinkedHashMap<>();
    private final List<EcouteurMarche> ecouteurs = new CopyOnWriteArrayList<>();
    private final List<ObservateurCours> observateurs = new CopyOnWriteArrayList<>();
    private final Map<String, Compte> grosPorteurs = new ConcurrentHashMap<>();
    private final Map<String, Compte> sessionsGrosPorteurs = new ConcurrentHashMap<>();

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
                            c.crediter(q * o.coupon(), "Coupon " + o.getCode() + " x" + q);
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
     * Exécute un ordre pour le compte donné, de façon atomique pour ce compte :
     * vérification de la provision ou des titres, exécution sur le marché, frais,
     * mise à jour des liquidités et du portefeuille.
     */
    ExecutionOrdre passerOrdre(Compte compte, String nomPortefeuille, String code, Sens sens,
                               long quantite, double tauxFrais, double fraisMin) throws BourseException {
        Titre titre = titreExistant(code);
        ExecutionOrdre exec;
        synchronized (compte) {
            Portefeuille pf = compte.portefeuille(nomPortefeuille);
            if (sens == Sens.VENTE && pf.quantite(titre.getCode()) < quantite) {
                throw new BourseException(String.format("Titres insuffisants : %d %s dans « %s ».",
                        pf.quantite(titre.getCode()), titre.getCode(), pf.getNom()));
            }
            double budget = sens == Sens.ACHAT
                    ? (compte.getLiquidites() - fraisMin) / (1 + tauxFrais)
                    : Double.MAX_VALUE;
            double[] r;
            try {
                r = titre.executer(sens, quantite, budget);
            } catch (Titre.ExecutionRefusee e) {
                throw new BourseException(e.getMessage());
            }
            double prix = r[0];
            double brut = prix * quantite;
            double frais = Math.max(fraisMin, brut * tauxFrais);
            String libelle = String.format("%s %d %s à %.4f € (%s)",
                    sens == Sens.ACHAT ? "Achat" : "Vente", quantite, titre.getCode(), prix, pf.getNom());
            if (sens == Sens.ACHAT) {
                compte.debiter(brut + frais, libelle);
                pf.ajouter(titre.getCode(), quantite, (brut + frais) / quantite);
            } else {
                frais = Math.min(frais, brut);
                pf.retirer(titre.getCode(), quantite);
                compte.crediter(brut - frais, libelle);
            }
            exec = new ExecutionOrdre(titre.getCode(), sens, quantite, prix, frais, r[1], r[2]);
            compte.enregistrer();
            compte.enregistrerOrdre(exec);
        }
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
    public String connecterGrosPorteur(String nom, double capitalInitial) throws BourseException {
        if (nom == null || nom.isBlank()) {
            throw new BourseException("Nom de gros porteur vide.");
        }
        if (capitalInitial < 0) {
            throw new BourseException("Capital négatif.");
        }
        Compte compte = grosPorteurs.computeIfAbsent(nom, n -> {
            Compte c = new Compte(n);
            synchronized (c) {
                c.crediter(capitalInitial, "Apport initial");
                Persistance p = persistance;
                if (p != null) {
                    p.inscrire(c, Persistance.GROS_PORTEUR, Persistance.ETABLISSEMENT_MARCHE, n);
                }
            }
            System.out.printf("[Marché] Nouveau gros porteur « %s » avec %.0f €%n", n, capitalInitial);
            return c;
        });
        String jeton = UUID.randomUUID().toString();
        sessionsGrosPorteurs.put(jeton, compte);
        return jeton;
    }

    private Compte compteGrosPorteurParJeton(String jeton) throws BourseException {
        Compte c = jeton == null ? null : sessionsGrosPorteurs.get(jeton);
        if (c == null) {
            throw new BourseException("Session de gros porteur invalide.");
        }
        return c;
    }

    @Override
    public ExecutionOrdre ordreGrosPorteur(String jeton, String code, Sens sens, long quantite)
            throws BourseException {
        Compte c = compteGrosPorteurParJeton(jeton);
        ExecutionOrdre e = passerOrdre(c, Compte.PORTEFEUILLE_PRINCIPAL, code, sens, quantite, FRAIS_GROS_PORTEUR, 0);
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
