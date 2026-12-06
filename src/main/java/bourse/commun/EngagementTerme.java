package bourse.commun;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Ordre à terme (option à terme) : exécuté au marché le jour où il est passé (les titres
 * entrent ou sortent du portefeuille aussitôt), mais réglé en espèces seulement à la fin
 * du mois simulé où il a été passé.
 *
 * @param montant  mouvement d'espèces au règlement : négatif pour un achat (prix + frais),
 *                 positif pour une vente (prix − frais)
 * @param echeance mois de règlement, au format {@code AAAA-MM}
 */
public record EngagementTerme(long id, Sens sens, String code, long quantite, double prix, double frais,
                              double montant, String portefeuille, LocalDateTime creeLe, String dateSimulee,
                              String echeance, String echeanceLibelle) implements Serializable {

    /** « Achat à terme 10 NEXA à 132,40 €, réglé fin février 2026 ». */
    public String description() {
        return String.format(java.util.Locale.FRANCE, "%s à terme %d %s à %.2f €, réglé fin %s",
                sens == Sens.ACHAT ? "Achat" : "Vente", quantite, code, prix, echeanceLibelle);
    }
}
