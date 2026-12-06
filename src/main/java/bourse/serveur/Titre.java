package bourse.serveur;

import bourse.commun.InfoTitre;
import bourse.commun.Sens;
import bourse.commun.TypeTitre;

import java.util.Random;

/**
 * Titre coté sur le marché. Toutes les opérations sur le cours sont synchronisées :
 * la cotation périodique et les ordres concurrents ne peuvent pas s'entrelacer.
 *
 * <p>Modèle d'impact de marché : un ordre de {@code q} titres déplace le cours de
 * {@code COEF_IMPACT * q / liquidite} (en relatif), plafonné à {@code IMPACT_MAX}.
 * Le prix d'exécution est la moyenne du cours avant et après l'ordre : un gros ordre
 * « mange » le carnet et paie donc un prix moyen défavorable.
 */
public abstract class Titre {

    static final double COEF_IMPACT = 0.2;
    static final double IMPACT_MAX = 0.15;

    protected final String code;
    protected final String libelle;
    /** Volume « absorbable » par le marché : plus il est faible, plus le titre est sensible aux gros ordres. */
    protected final long liquidite;
    protected double cours;
    protected double coursOuverture;

    /** Derniers cours (tampon circulaire), pour tracer les courbes dès l'ouverture d'une fenêtre. */
    private static final int TAILLE_HISTORIQUE = 300;
    private final double[] historique = new double[TAILLE_HISTORIQUE];
    private int nbPoints;
    private int prochain;

    /** Cours de clôture de chaque pas de cotation (sans les cours intermédiaires des ordres). */
    private final double[] historiquePas = new double[TAILLE_HISTORIQUE];
    private int nbPas;
    private int prochainPas;
    /** Dernier pas de cotation appliqué (-1 : aucun). */
    private long dernierPas = -1;

    /** Fonction paramétrique de la valeur sur le marché international (null : marche aléatoire interne). */
    private volatile FonctionValeur fonction;

    protected Titre(String code, String libelle, long liquidite) {
        this.code = code;
        this.libelle = libelle;
        this.liquidite = liquidite;
    }

    public String getCode() {
        return code;
    }

    public String getLibelle() {
        return libelle;
    }

    public abstract TypeTitre type();

    /** Caractéristiques propres affichées aux clients. */
    protected abstract String details();

    /** Évolution aléatoire du cours lors d'un pas de cotation. */
    protected abstract void evoluer(Random alea);

    /** Applique un choc relatif sur le cours (+0,02 = +2 %). */
    protected abstract void appliquerImpact(double impactRelatif);

    public synchronized double getCours() {
        return cours;
    }

    /** Pas de cotation autonome (sans gestionnaire de valeur) : marche aléatoire interne. */
    synchronized void pasDeCotation(Random alea) {
        evoluer(alea);
        enregistrer();
        dernierPas++;
        ajouterPointPas(cours);
    }

    /**
     * Applique la valeur de référence calculée pour ce pas par le gestionnaire de valeur du
     * titre. Sans effet si le pas est déjà appliqué : plusieurs gestionnaires de banque
     * peuvent recevoir la même demande, le titre ne bouge qu'une fois.
     *
     * @return vrai si le cours a été mis à jour
     */
    synchronized boolean coter(long pas, double reference, Random alea) {
        if (pas <= dernierPas || !Double.isFinite(reference) || !referenceAdmissible(reference)) {
            return false;
        }
        suivre(reference, alea);
        enregistrer();
        dernierPas = pas;
        ajouterPointPas(cours);
        return true;
    }

    public synchronized long dernierPas() {
        return dernierPas;
    }

    /** Reprise après rechargement : le prochain pas attendu suit celui de la base. */
    synchronized void reprendreAuPas(long pas) {
        dernierPas = pas;
    }

    /** Fait évoluer le cours vers la valeur de référence du marché international. */
    protected abstract void suivre(double reference, Random alea);

    /** Valeur de référence actuelle (point de départ de la fonction paramétrique). */
    protected double reference() {
        return etatInterne();
    }

    /** Garde-fou contre une demande aberrante (un rendement de 500 %, un prix négatif...). */
    protected boolean referenceAdmissible(double reference) {
        return reference > 0;
    }

    public FonctionValeur fonction() {
        return fonction;
    }

    public void utiliserFonction(FonctionValeur f) {
        fonction = f;
    }

    /** Cours de clôture des derniers pas, du plus ancien au plus récent (le dernier est celui de {@link #dernierPas()}). */
    public synchronized double[] historiqueParPas() {
        double[] res = new double[nbPas];
        int debut = (prochainPas - nbPas + TAILLE_HISTORIQUE) % TAILLE_HISTORIQUE;
        for (int i = 0; i < nbPas; i++) {
            res[i] = historiquePas[(debut + i) % TAILLE_HISTORIQUE];
        }
        return res;
    }

    private void ajouterPointPas(double valeur) {
        historiquePas[prochainPas] = valeur;
        prochainPas = (prochainPas + 1) % TAILLE_HISTORIQUE;
        nbPas = Math.min(nbPas + 1, TAILLE_HISTORIQUE);
    }

    private void enregistrer() {
        ajouterPoint(cours);
    }

    private void ajouterPoint(double valeur) {
        historique[prochain] = valeur;
        prochain = (prochain + 1) % TAILLE_HISTORIQUE;
        nbPoints = Math.min(nbPoints + 1, TAILLE_HISTORIQUE);
    }

    /** Variable d'état propre au type (valeur fondamentale, rendement), pour la persistance. */
    protected abstract double etatInterne();

    protected abstract void restaurerEtatInterne(double valeur);

    /** {cours, cours d'ouverture, état interne}, lus de façon cohérente. */
    synchronized double[] etatPersistant() {
        return new double[]{cours, coursOuverture, etatInterne()};
    }

    /** Recharge l'état enregistré en base, avant le démarrage de la cotation. */
    synchronized void restaurer(double cours, double coursOuverture, double etatInterne, double[] points) {
        this.cours = cours;
        this.coursOuverture = coursOuverture;
        restaurerEtatInterne(etatInterne);
        nbPoints = 0;
        prochain = 0;
        nbPas = 0;
        prochainPas = 0;
        for (double v : points) {
            ajouterPoint(v);
            ajouterPointPas(v);
        }
    }

    /** Historique des cours, du plus ancien au plus récent. */
    public synchronized double[] historique() {
        double[] res = new double[nbPoints];
        int debut = (prochain - nbPoints + TAILLE_HISTORIQUE) % TAILLE_HISTORIQUE;
        for (int i = 0; i < nbPoints; i++) {
            res[i] = historique[(debut + i) % TAILLE_HISTORIQUE];
        }
        return res;
    }

    public synchronized InfoTitre info() {
        return new InfoTitre(code, libelle, type(), cours, coursOuverture, details());
    }

    private double impactRelatif(long quantite) {
        return Math.min(IMPACT_MAX, COEF_IMPACT * quantite / liquidite);
    }

    /** Prix moyen auquel s'exécuterait un ordre, compte tenu de son propre impact. */
    public synchronized double prixExecutionPrevu(Sens sens, long quantite) {
        return cours * (1 + sens.signe() * impactRelatif(quantite) / 2);
    }

    /** Contrôle fait juste avant l'exécution, sous le verrou du titre, avec le prix définitif. */
    interface Validation {
        void verifier(double prixUnitaire) throws ExecutionRefusee;
    }

    /**
     * Exécute un ordre de manière atomique. Le prix (moyen, impact compris) est arrondi au
     * centime, puis soumis à {@code validation} : si elle refuse, le cours ne bouge pas.
     *
     * @return {prix d'exécution, cours avant, cours après}
     */
    synchronized double[] executer(Sens sens, long quantite, Validation validation) throws ExecutionRefusee {
        if (quantite <= 0) {
            throw new ExecutionRefusee("La quantité doit être positive.");
        }
        double prix = Math.max(0.01, Centimes.arrondi(prixExecutionPrevu(sens, quantite)));
        validation.verifier(prix);
        double avant = cours;
        appliquerImpact(sens.signe() * impactRelatif(quantite));
        enregistrer();
        return new double[]{prix, avant, cours};
    }

    /** Levée quand le marché refuse un ordre ; convertie en BourseException par l'appelant. */
    static class ExecutionRefusee extends Exception {
        private static final long serialVersionUID = 1L;

        ExecutionRefusee(String message) {
            super(message);
        }
    }
}
