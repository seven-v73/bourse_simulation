package bourse.commun;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Jour de bourse simulé : un pas de cotation correspond à un jour ouvré. Les unités de
 * temps des règles de gestion (découvert depuis N jours, inactivité depuis M jours) et
 * l'échéance des ordres à terme (fin du mois) s'expriment dans ce calendrier.
 *
 * @param pas       numéro du pas de cotation
 * @param date      jour simulé (jours ouvrés, sans week-ends)
 * @param finDeMois vrai le dernier jour ouvré du mois : règlement des ordres à terme
 */
public record DateSimulee(long pas, LocalDate date, boolean finDeMois) implements Serializable {

    private static final DateTimeFormatter COURT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRANCE);
    private static final DateTimeFormatter MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE);

    /** « 12 févr. 2026 ». */
    public String libelle() {
        return date.format(COURT);
    }

    /** « février 2026 ». */
    public String mois() {
        return date.format(MOIS);
    }
}
