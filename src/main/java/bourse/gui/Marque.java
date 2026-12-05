package bourse.gui;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JComponent;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Identité visuelle de l'application : nom, slogan, emblème et icônes de fenêtre. */
final class Marque {

    static final String NOM = "Cotalis";
    static final String SLOGAN = "Simulation boursière distribuée";

    /** Bleu nuit de la marque. */
    static final Color BLEU_NUIT = new Color(0x0B1B34);

    private static final String DOSSIER = "bourse/gui/marque/";
    private static final int[] TAILLES_ICONES = {16, 24, 32, 48, 64, 128, 256};
    private static List<Image> icones;

    private Marque() {
    }

    /**
     * À appeler avant l'ouverture de la première fenêtre : nom d'application pour le
     * gestionnaire de fenêtres (classe X11) et icône posée sur toutes les fenêtres.
     */
    static void installer() {
        nommerApplication();
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() instanceof Window w) {
                w.setIconImages(icones());
            }
        }, AWTEvent.WINDOW_EVENT_MASK);
    }

    /** Sous X11 / XWayland, la classe de fenêtre sert au regroupement dans la barre des tâches. */
    private static void nommerApplication() {
        try {
            Toolkit tk = Toolkit.getDefaultToolkit();
            java.lang.reflect.Field f = tk.getClass().getDeclaredField("awtAppClassName");
            f.setAccessible(true);
            f.set(tk, NOM);
        } catch (Exception | LinkageError ignored) {
            // autre système, ou module non ouvert : le nom par défaut est conservé
        }
    }

    /** Icônes de fenêtre, de 16 à 256 px (marque agrandie en dessous de 48 px). */
    static synchronized List<Image> icones() {
        if (icones == null) {
            icones = new ArrayList<>();
            for (int t : TAILLES_ICONES) {
                try (InputStream in = Marque.class.getClassLoader().getResourceAsStream(DOSSIER + "icone-" + t + ".png")) {
                    if (in != null) {
                        icones.add(ImageIO.read(in));
                    }
                } catch (IOException ignored) {
                    // icône manquante : on passe à la suivante
                }
            }
        }
        return icones;
    }

    /**
     * Emblème vectoriel à la taille demandée. Le bleu nuit de la marque passe en blanc
     * dans le thème sombre ; le vert reste inchangé.
     */
    static Icon embleme(int taille) {
        FlatSVGIcon icone = new FlatSVGIcon(DOSSIER + "embleme.svg", taille, taille);
        icone.setColorFilter(new FlatSVGIcon.ColorFilter(c ->
                Theme.sombre() && c.getRGB() == BLEU_NUIT.getRGB() ? Color.WHITE : c));
        return icone;
    }

    /** Composant affichant l'emblème. */
    static JComponent composant(int taille) {
        Icon icone = embleme(taille);
        JComponent c = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                icone.paintIcon(this, g, 0, (getHeight() - taille) / 2);
            }
        };
        c.setPreferredSize(new Dimension(taille, taille));
        return c;
    }
}
