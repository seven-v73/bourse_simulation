package bourse.serveur;

import java.util.Locale;
import java.util.Random;

/**
 * Fonctions paramétriques fournies, et lecture de leur écriture dans le catalogue :
 *
 * <ul>
 *   <li>{@code aleatoire(derive, volatilite)} : marche aléatoire log-normale (mouvement brownien
 *       géométrique), {@code v(t+1) = v(t) · exp(derive − volatilite²/2 + volatilite · ε)} ;</li>
 *   <li>{@code cycle(amplitude, periode, derive, volatilite)} : tendance brownienne modulée par
 *       un cycle, {@code v(t) = b(t) · (1 + amplitude · sin(2πt / periode))} ;</li>
 *   <li>{@code retour(niveau, vitesse, volatilite)} : retour à la moyenne (Ornstein-Uhlenbeck),
 *       {@code v(t+1) = v(t) + vitesse · (niveau − v(t)) + volatilite · ε} — pour les taux.</li>
 * </ul>
 * ε suit une loi normale centrée réduite.
 */
public final class Fonctions {

    private Fonctions() {
    }

    /** Lit une fonction du catalogue : « cycle(0.04, 120, 0.0002, 0.003) ». */
    public static FonctionValeur lire(String ecriture) {
        String e = ecriture.trim();
        int ouvrante = e.indexOf('(');
        if (ouvrante < 0 || !e.endsWith(")")) {
            throw new IllegalArgumentException("Fonction illisible : " + ecriture);
        }
        String nom = e.substring(0, ouvrante).trim().toLowerCase(Locale.ROOT);
        String[] morceaux = e.substring(ouvrante + 1, e.length() - 1).split(",");
        double[] p = new double[morceaux.length];
        for (int i = 0; i < p.length; i++) {
            p[i] = Double.parseDouble(morceaux[i].trim());
        }
        return switch (nom) {
            case "aleatoire" -> {
                attendre(nom, p, 2);
                yield new Aleatoire(p[0], p[1]);
            }
            case "cycle" -> {
                attendre(nom, p, 4);
                yield new Cycle(p[0], p[1], p[2], p[3]);
            }
            case "retour" -> {
                attendre(nom, p, 3);
                yield new Retour(p[0], p[1], p[2]);
            }
            default -> throw new IllegalArgumentException("Fonction inconnue : " + nom);
        };
    }

    private static void attendre(String nom, double[] p, int n) {
        if (p.length != n) {
            throw new IllegalArgumentException(nom + " attend " + n + " paramètres");
        }
    }

    private static String nombres(double... p) {
        StringBuilder sb = new StringBuilder();
        for (double v : p) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(v == Math.rint(v) && Math.abs(v) < 1e9 ? String.valueOf((long) v) : String.valueOf(v));
        }
        return sb.toString();
    }

    /** Mouvement brownien géométrique. */
    public record Aleatoire(double derive, double volatilite) implements FonctionValeur {
        @Override
        public double suivante(double precedente, long pas, Random alea) {
            return Math.max(0.01, precedente * Math.exp(derive - volatilite * volatilite / 2 + volatilite * alea.nextGaussian()));
        }

        @Override
        public String description() {
            return "aleatoire(" + nombres(derive, volatilite) + ")";
        }
    }

    /**
     * Tendance brownienne modulée par un cycle (saisonnalité). La tendance est retrouvée à
     * partir de la valeur précédente, ce qui rend la fonction sans état.
     */
    public record Cycle(double amplitude, double periode, double derive, double volatilite) implements FonctionValeur {
        @Override
        public double suivante(double precedente, long pas, Random alea) {
            double base = precedente / facteur(pas - 1);
            base *= Math.exp(derive - volatilite * volatilite / 2 + volatilite * alea.nextGaussian());
            return Math.max(0.01, base * facteur(pas));
        }

        private double facteur(long t) {
            return 1 + amplitude * Math.sin(2 * Math.PI * t / periode);
        }

        @Override
        public String description() {
            return "cycle(" + nombres(amplitude, periode, derive, volatilite) + ")";
        }
    }

    /** Retour à la moyenne (Ornstein-Uhlenbeck), pour un taux. */
    public record Retour(double niveau, double vitesse, double volatilite) implements FonctionValeur {
        @Override
        public double suivante(double precedente, long pas, Random alea) {
            return Math.max(-0.04, precedente + vitesse * (niveau - precedente) + volatilite * alea.nextGaussian());
        }

        @Override
        public String description() {
            return "retour(" + nombres(niveau, vitesse, volatilite) + ")";
        }
    }
}
