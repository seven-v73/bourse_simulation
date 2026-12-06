package bourse.serveur;

import bourse.commun.DateSimulee;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Calendrier de la simulation : le pas de cotation n° 0 est le 2 janvier 2026, et chaque
 * pas suivant est le jour ouvré suivant (les week-ends sont sautés). Avec la période par
 * défaut (2 s par pas), un mois de bourse dure environ 45 secondes.
 */
public final class Calendrier {

    /** Premier jour de la simulation (un vendredi). */
    static final LocalDate DEBUT = LocalDate.of(2026, 1, 2);
    /** Jours de bourse par an (détachement des coupons). */
    public static final int JOURS_PAR_AN = 252;

    private Calendrier() {
    }

    /** Jour ouvré correspondant au pas donné. */
    public static LocalDate date(long pas) {
        LocalDate d = DEBUT;
        long semaines = Math.max(0, pas) / 5;
        d = d.plusWeeks(semaines);
        for (long reste = Math.max(0, pas) % 5; reste > 0; reste--) {
            d = suivant(d);
        }
        return d;
    }

    private static LocalDate suivant(LocalDate d) {
        LocalDate s = d.plusDays(1);
        while (s.getDayOfWeek() == DayOfWeek.SATURDAY || s.getDayOfWeek() == DayOfWeek.SUNDAY) {
            s = s.plusDays(1);
        }
        return s;
    }

    /** Vrai si le pas est le dernier jour ouvré de son mois. */
    public static boolean finDeMois(long pas) {
        return date(pas).getMonth() != date(pas + 1).getMonth();
    }

    public static YearMonth mois(long pas) {
        return YearMonth.from(date(pas));
    }

    public static DateSimulee simulee(long pas) {
        return new DateSimulee(pas, date(pas), finDeMois(pas));
    }
}
