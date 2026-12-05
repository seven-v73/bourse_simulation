package bourse.gui;

import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Notification éphémère qui glisse depuis le bas à droite de la fenêtre, puis
 * s'efface d'elle-même. Les notifications s'empilent.
 */
final class Toast extends JComponent {

    enum Genre { SUCCES, ERREUR, INFO }

    private static final int LARGEUR = 380;
    private static final int MARGE = 18;
    private static final int DUREE_MS = 4000;
    private static final List<Toast> ACTIFS = new ArrayList<>();

    private final Genre genre;
    private final String titre;
    private final String message;
    private final JLayeredPane calque;
    private double apparition;
    private double yCourant = Double.NaN;
    private final int hauteur;

    private Toast(JLayeredPane calque, Genre genre, String titre, String message) {
        this.calque = calque;
        this.genre = genre;
        this.titre = titre;
        this.message = message;
        this.hauteur = message == null || message.isBlank() ? 54 : 72;
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                fermer();
            }
        });
    }

    static void succes(Component c, String titre, String message) {
        afficher(c, Genre.SUCCES, titre, message);
    }

    static void erreur(Component c, String titre, String message) {
        afficher(c, Genre.ERREUR, titre, message);
    }

    static void info(Component c, String titre, String message) {
        afficher(c, Genre.INFO, titre, message);
    }

    static void afficher(Component c, Genre genre, String titre, String message) {
        JRootPane racine = c instanceof JRootPane r ? r : SwingUtilities.getRootPane(c);
        if (racine == null) {
            return;
        }
        JLayeredPane calque = racine.getLayeredPane();
        Toast t = new Toast(calque, genre, titre, message);
        calque.add(t, JLayeredPane.POPUP_LAYER);
        ACTIFS.add(t);
        disposer();
        Anim.animer(320, p -> {
            t.apparition = p;
            disposer();
        }, null);
        Timer fin = new Timer(DUREE_MS, e -> t.fermer());
        fin.setRepeats(false);
        fin.start();
    }

    private void fermer() {
        if (!ACTIFS.contains(this)) {
            return;
        }
        double depart = apparition;
        Anim.animer(260, p -> {
            apparition = depart * (1 - p);
            repaint();
        }, () -> {
            ACTIFS.remove(this);
            calque.remove(this);
            calque.repaint();
            Anim.animer(300, q -> disposer(), null);
        });
    }

    /** Empile les notifications de chaque fenêtre, la plus récente en bas. */
    private static void disposer() {
        for (JLayeredPane calque : ACTIFS.stream().map(t -> t.calque).distinct().toList()) {
            int y = calque.getHeight() - MARGE;
            List<Toast> pile = ACTIFS.stream().filter(t -> t.calque == calque).toList();
            for (int i = pile.size() - 1; i >= 0; i--) {
                Toast t = pile.get(i);
                y -= t.hauteur;
                double cibleY = y;
                t.yCourant = Double.isNaN(t.yCourant) ? cibleY : Anim.lerp(t.yCourant, cibleY, 0.35);
                int glisse = (int) ((1 - t.apparition) * 40);
                t.setBounds(calque.getWidth() - LARGEUR - MARGE, (int) t.yCourant + glisse, LARGEUR, t.hauteur);
                t.repaint();
                y -= 10;
            }
        }
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, Math.min(1, apparition))));
        Color teinte = switch (genre) {
            case SUCCES -> Theme.hausse();
            case ERREUR -> Theme.baisse();
            default -> Theme.accent();
        };
        int l = getWidth();
        int h = getHeight();
        g.setColor(new Color(0, 0, 0, 60));
        g.fillRoundRect(2, 4, l - 4, h - 4, 16, 16);
        g.setColor(Theme.sombre() ? Theme.surfaceSurvol() : Color.WHITE);
        g.fillRoundRect(0, 0, l - 2, h - 4, 16, 16);
        g.setColor(Theme.alpha(teinte, 140));
        g.drawRoundRect(0, 0, l - 3, h - 5, 16, 16);
        g.setColor(teinte);
        g.fillRoundRect(0, 10, 4, h - 24, 4, 4);

        String icone = switch (genre) {
            case SUCCES -> "valide";
            case ERREUR -> "erreur";
            default -> "info";
        };
        Theme.icone(icone, 22, teinte).paintIcon(this, g, 16, (h - 4) / 2 - 11);

        g.setFont(Theme.police(Font.BOLD, 13.5f));
        g.setColor(Theme.texte());
        FontMetrics fm = g.getFontMetrics();
        boolean deuxLignes = message != null && !message.isBlank();
        int yTitre = deuxLignes ? 26 : (h - 4 + fm.getAscent() - fm.getDescent()) / 2;
        g.drawString(couper(titre, fm, l - 70), 50, yTitre);
        if (deuxLignes) {
            g.setFont(Theme.police(Font.PLAIN, 12.5f));
            g.setColor(Theme.texteDiscret());
            g.drawString(couper(message, g.getFontMetrics(), l - 70), 50, 47);
        }
        g.dispose();
    }

    private static String couper(String s, FontMetrics fm, int max) {
        if (fm.stringWidth(s) <= max) {
            return s;
        }
        while (s.length() > 1 && fm.stringWidth(s + "…") > max) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }
}
