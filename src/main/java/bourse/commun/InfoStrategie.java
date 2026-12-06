package bourse.commun;

import java.io.Serializable;

/** Stratégie automatique disponible pour les gros porteurs. */
public record InfoStrategie(String nom, String description) implements Serializable {
}
