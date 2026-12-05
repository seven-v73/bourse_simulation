package bourse.commun;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Une ligne de l'historique d'un compte. Montant positif = crédit, négatif = débit. */
public record Operation(LocalDateTime date, String libelle, double montant) implements Serializable {
}
