package bourse.gui;

import javax.swing.Timer;
import java.util.function.DoubleConsumer;

/** Petites animations à ~60 images/s, exécutées sur le fil graphique. */
final class Anim {

    static final int IMAGE_MS = 16;

    private Anim() {
    }

    /** Accélération puis décélération douce. */
    static double easeOutCubic(double t) {
        double u = 1 - t;
        return 1 - u * u * u;
    }

    static double easeInOut(double t) {
        return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /**
     * Lance une animation de {@code dureeMs} : {@code etape} reçoit la progression
     * entre 0 et 1 (déjà adoucie), puis {@code fin} est appelé.
     *
     * @return le minuteur, pour pouvoir l'arrêter
     */
    static Timer animer(int dureeMs, DoubleConsumer etape, Runnable fin) {
        long debut = System.nanoTime();
        Timer t = new Timer(IMAGE_MS, null);
        t.addActionListener(e -> {
            double p = Math.min(1, (System.nanoTime() - debut) / 1e6 / dureeMs);
            etape.accept(easeOutCubic(p));
            if (p >= 1) {
                t.stop();
                if (fin != null) {
                    fin.run();
                }
            }
        });
        t.setCoalesce(true);
        t.start();
        return t;
    }
}
