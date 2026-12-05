package bourse.serveur;

import bourse.commun.BourseException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Montants en centimes entiers ({@code long}) : les soldes ne dérivent jamais à cause
 * des arrondis des nombres à virgule. Les cours restent des réels, mais tout prix
 * d'exécution est arrondi au centime (le « pas de cotation »).
 */
final class Centimes {

    /** Montant maximal d'un dépôt ou d'un retrait (10 millions d'euros fictifs). */
    static final long MOUVEMENT_MAX = 10_000_000_00L;

    private Centimes() {
    }

    static long de(double euros) {
        return Math.round(euros * 100);
    }

    static double euros(long centimes) {
        return centimes / 100.0;
    }

    /** Cours arrondi au centime. */
    static double arrondi(double euros) {
        return Math.round(euros * 100) / 100.0;
    }

    /** Montant saisi par un utilisateur : fini, strictement positif, plafonné. */
    static long saisie(double euros, long maxCentimes) throws BourseException {
        if (!Double.isFinite(euros) || euros <= 0) {
            throw new BourseException("Le montant doit être un nombre positif.");
        }
        long c = de(euros);
        if (c <= 0) {
            throw new BourseException("Le montant minimal est de 0,01 €.");
        }
        if (c > maxCentimes) {
            throw new BourseException(String.format("Montant trop élevé (%,.2f € au plus).", euros(maxCentimes)));
        }
        return c;
    }

    static BigDecimal decimal(long centimes) {
        return BigDecimal.valueOf(centimes, 2);
    }

    static long depuis(BigDecimal montant) {
        return montant.setScale(2, RoundingMode.HALF_EVEN).unscaledValue().longValueExact();
    }
}
