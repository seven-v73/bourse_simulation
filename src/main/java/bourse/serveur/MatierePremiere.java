package bourse.serveur;

import bourse.commun.TypeTitre;

/**
 * Matière première (or, pétrole, blé...) : même dynamique qu'une action autour d'une
 * valeur fondamentale, souvent cyclique (saisonnalité) dans le catalogue. Cette catégorie
 * montre l'ajout d'un type d'actif : une sous-classe et une ligne dans
 * {@link Catalogue#CATEGORIES}.
 */
public class MatierePremiere extends Action {

    private final String unite;

    public MatierePremiere(String code, String libelle, double coursInitial, double volatilite, long liquidite,
                           String unite) {
        super(code, libelle, coursInitial, volatilite, liquidite);
        this.unite = unite;
    }

    @Override
    public TypeTitre type() {
        return TypeTitre.MATIERE_PREMIERE;
    }

    @Override
    protected String details() {
        return "cotée par " + unite + ", " + super.details();
    }
}
