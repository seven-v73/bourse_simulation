package bourse.serveur;

import bourse.commun.TypeTitre;

import java.util.Random;

/**
 * Obligation à coupon annuel. Le cours n'évolue pas directement : c'est le rendement
 * exigé par le marché qui fluctue (autour d'un taux de référence), et le cours en
 * découle par actualisation des flux futurs. Un gros achat fait monter le prix,
 * donc baisser le rendement, et inversement.
 *
 * <p>Simplification : la maturité résiduelle reste fixe pendant la simulation.
 */
public class Obligation extends Titre {

    private static final double RAPPEL = 0.05;
    private static final double VOL_TAUX = 0.00015;

    private final double nominal;
    private final double tauxCoupon;
    private final int maturite;
    private final double tauxReference;
    private double rendement;

    public Obligation(String code, String libelle, double nominal, double tauxCoupon,
                      int maturite, double tauxReference, long liquidite) {
        super(code, libelle, liquidite);
        this.nominal = nominal;
        this.tauxCoupon = tauxCoupon;
        this.maturite = maturite;
        this.tauxReference = tauxReference;
        this.rendement = tauxReference;
        this.cours = prix(rendement);
        this.coursOuverture = cours;
    }

    @Override
    public TypeTitre type() {
        return TypeTitre.OBLIGATION;
    }

    /** Montant du coupon annuel versé par titre détenu. */
    public double coupon() {
        return nominal * tauxCoupon;
    }

    @Override
    protected String details() {
        return String.format("nominal %.0f €, coupon %.2f %%, %d ans, rendement %.3f %%",
                nominal, tauxCoupon * 100, maturite, rendement * 100);
    }

    /** Prix actuariel pour un rendement donné. */
    private double prix(double taux) {
        double p = 0;
        double actualisation = 1;
        for (int t = 1; t <= maturite; t++) {
            actualisation /= 1 + taux;
            p += coupon() * actualisation;
        }
        return p + nominal * actualisation;
    }

    /** Rendement correspondant à un prix (le prix est décroissant en taux : dichotomie). */
    private double rendementPour(double prixCible) {
        double bas = -0.05;
        double haut = 1.0;
        for (int i = 0; i < 80; i++) {
            double milieu = (bas + haut) / 2;
            if (prix(milieu) > prixCible) {
                bas = milieu;
            } else {
                haut = milieu;
            }
        }
        return (bas + haut) / 2;
    }

    @Override
    protected void evoluer(Random alea) {
        rendement += VOL_TAUX * alea.nextGaussian() + RAPPEL * (tauxReference - rendement);
        rendement = Math.max(-0.04, rendement);
        cours = prix(rendement);
    }

    /** La référence est le rendement exigé par le marché : le rendement du titre s'en rapproche. */
    @Override
    protected void suivre(double reference, Random alea) {
        rendement += VOL_TAUX * alea.nextGaussian() + RAPPEL * (reference - rendement);
        rendement = Math.max(-0.04, rendement);
        cours = prix(rendement);
    }

    @Override
    protected boolean referenceAdmissible(double reference) {
        return reference > -0.04 && reference < 0.5;
    }

    @Override
    protected double etatInterne() {
        return rendement;
    }

    @Override
    protected void restaurerEtatInterne(double valeur) {
        rendement = valeur;
    }

    @Override
    protected void appliquerImpact(double impactRelatif) {
        rendement = rendementPour(cours * (1 + impactRelatif));
        cours = prix(rendement);
    }
}
