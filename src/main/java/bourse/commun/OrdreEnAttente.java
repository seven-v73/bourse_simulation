package bourse.commun;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Ordre conditionnel en attente chez la banque.
 *
 * @param prix limite (ordre à cours limité) ou seuil de déclenchement (stop), au centime
 */
public record OrdreEnAttente(long id, TypeOrdre type, Sens sens, String code, long quantite,
                             double prix, String portefeuille, LocalDateTime creeLe) implements Serializable {

    /** Description courte : « Achat limite 10 NEXA à 98,50 € ». */
    public String description() {
        return String.format(java.util.Locale.FRANCE, "%s %s %d %s %s %.2f €",
                sens == Sens.ACHAT ? "Achat" : "Vente", type.libelle().toLowerCase(), quantite, code,
                type == TypeOrdre.LIMITE ? "à" : "si le cours atteint", prix);
    }
}
