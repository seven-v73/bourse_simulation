package bourse.serveur;

import bourse.commun.TypeTitre;

import java.util.Random;

/**
 * Action : le cours suit une marche aléatoire log-normale autour d'une valeur
 * fondamentale, vers laquelle il revient progressivement. Les chocs provoqués par
 * les gros porteurs déplacent le cours mais pas la valeur fondamentale : ils se
 * résorbent donc peu à peu, comme sur un vrai marché.
 */
public class Action extends Titre {


    private static final double RAPPEL = 0.03;

    private final double volatilite;
    private double valeurFondamentale;

    public Action(String code, String libelle, double coursInitial, double volatilite, long liquidite) {
        super(code, libelle, liquidite);
        this.cours = coursInitial;
        this.coursOuverture = coursInitial;
        this.valeurFondamentale = coursInitial;
        this.volatilite = volatilite;
    }

    @Override
    public TypeTitre type() {
        return TypeTitre.ACTION;
    }

    @Override
    protected String details() {
        return String.format("volatilité %.1f %%/pas", volatilite * 100);
    }

    @Override
    protected void evoluer(Random alea) {
        valeurFondamentale *= Math.exp(volatilite * 0.3 * alea.nextGaussian());
        cours *= Math.exp(volatilite * alea.nextGaussian());
        cours += RAPPEL * (valeurFondamentale - cours);
        cours = Math.max(0.01, cours);
    }

    /** La valeur fondamentale est donnée par le marché international ; le cours y revient peu à peu. */
    @Override
    protected void suivre(double reference, Random alea) {
        valeurFondamentale = reference;
        cours *= Math.exp(volatilite * alea.nextGaussian());
        cours += RAPPEL * (valeurFondamentale - cours);
        cours = Math.max(0.01, cours);
    }

    @Override
    protected double etatInterne() {
        return valeurFondamentale;
    }

    @Override
    protected void restaurerEtatInterne(double valeur) {
        valeurFondamentale = valeur;
    }

    @Override
    protected void appliquerImpact(double impactRelatif) {
        cours = Math.max(0.01, cours * (1 + impactRelatif));
    }
}
