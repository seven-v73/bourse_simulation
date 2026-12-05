package bourse.commun;

import java.io.Serializable;

/**
 * Photographie d'un titre à un instant donné, transmise aux clients distants.
 *
 * @param code           code mnémonique (ex. NEXA)
 * @param libelle        nom long
 * @param type           action ou obligation
 * @param cours          dernier cours
 * @param coursOuverture cours au démarrage de la séance (référence de la variation)
 * @param details        caractéristiques propres (coupon, rendement, maturité...)
 */
public record InfoTitre(String code, String libelle, TypeTitre type,
                        double cours, double coursOuverture, String details) implements Serializable {

    /** Variation en % depuis l'ouverture. */
    public double variation() {
        return coursOuverture == 0 ? 0 : (cours / coursOuverture - 1) * 100;
    }
}
