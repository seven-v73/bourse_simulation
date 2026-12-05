package bourse.gui;

import bourse.commun.InfoTitre;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Historique local des cours de chaque titre, initialisé depuis le serveur puis
 * enrichi à chaque mise à jour. Utilisé par les courbes et les sparklines.
 * À manipuler sur le fil graphique.
 */
final class HistoriqueCours {

    static final int POINTS_MAX = 300;

    private final Map<String, Deque<Double>> series = new HashMap<>();
    private final Map<String, InfoTitre> derniers = new HashMap<>();

    void charger(Map<String, double[]> historiques) {
        historiques.forEach((code, pts) -> {
            Deque<Double> d = new ArrayDeque<>();
            for (double p : pts) {
                d.addLast(p);
            }
            series.put(code, d);
        });
    }

    /** Ajoute un point par titre dont le cours a changé. */
    void ajouter(List<InfoTitre> titres) {
        for (InfoTitre t : titres) {
            derniers.put(t.code(), t);
            Deque<Double> d = series.computeIfAbsent(t.code(), c -> new ArrayDeque<>());
            if (d.isEmpty() || Math.abs(d.peekLast() - t.cours()) > 1e-9) {
                d.addLast(t.cours());
                if (d.size() > POINTS_MAX) {
                    d.removeFirst();
                }
            }
        }
    }

    double[] points(String code) {
        Deque<Double> d = series.get(code);
        if (d == null) {
            return new double[0];
        }
        double[] r = new double[d.size()];
        int i = 0;
        for (double v : d) {
            r[i++] = v;
        }
        return r;
    }

    /** Les {@code n} derniers points (pour les sparklines). */
    double[] derniers(String code, int n) {
        double[] tout = points(code);
        if (tout.length <= n) {
            return tout;
        }
        double[] r = new double[n];
        System.arraycopy(tout, tout.length - n, r, 0, n);
        return r;
    }

    InfoTitre info(String code) {
        return derniers.get(code);
    }
}
