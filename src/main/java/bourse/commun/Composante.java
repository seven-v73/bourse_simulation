package bourse.commun;

import java.io.Serializable;

/**
 * Une composante d'un portefeuille (une ligne) et l'historique de son cours par pas de
 * cotation : la valeur de la ligne au pas {@code pasFin - cours.length + 1 + i} vaut
 * {@code quantite * cours[i]}.
 */
public record Composante(String portefeuille, String code, String libelle, TypeTitre type, long quantite,
                         double[] cours) implements Serializable {

    public double[] valeurs() {
        double[] v = new double[cours.length];
        for (int i = 0; i < cours.length; i++) {
            v[i] = quantite * cours[i];
        }
        return v;
    }
}
