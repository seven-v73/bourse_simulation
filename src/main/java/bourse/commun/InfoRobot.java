package bourse.commun;

import java.io.Serializable;

/**
 * Gros porteur automatique du serveur : une activité (un fil) qui applique une stratégie.
 *
 * @param ordres nombre d'ordres exécutés depuis le démarrage
 */
public record InfoRobot(String nom, String strategie, String description, boolean actif, double valeur,
                        int ordres, String dernierOrdre) implements Serializable {
}
