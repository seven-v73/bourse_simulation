package bourse.commun;

import java.io.Serializable;

/**
 * Intervention d'un gros porteur sur un titre : sert à tracer l'évolution des composantes
 * des portefeuilles en fonction des gros porteurs.
 *
 * @param pas  pas de cotation pendant lequel l'ordre a été exécuté
 * @param date jour de bourse simulé
 */
public record InfluenceInfo(long pas, String date, String porteur, String code, Sens sens, long quantite,
                            double coursAvant, double coursApres) implements Serializable {

    /** Variation du cours provoquée par l'ordre, en %. */
    public double variationPourcent() {
        return coursAvant == 0 ? 0 : (coursApres / coursAvant - 1) * 100;
    }
}
