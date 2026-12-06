package bourse.commun;

import java.io.Serializable;
import java.util.List;

/** Consultation d'un compte : sa situation et ses 10 dernières opérations (les plus récentes d'abord). */
public record Consultation(EtatCompte etat, List<Operation> dernieresOperations) implements Serializable {
}
