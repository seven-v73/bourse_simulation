package bourse.commun;

import java.io.Serializable;

/**
 * Évolution de la valeur totale d'un compte, échantillonnée à intervalle régulier.
 *
 * @param instants instants des points (millisecondes depuis l'époque), croissants
 * @param valeurs  valeur totale (liquidités + titres) à chaque instant
 */
public record Evolution(long[] instants, double[] valeurs) implements Serializable {

    public int taille() {
        return valeurs.length;
    }
}
