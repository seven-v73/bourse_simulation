package bourse.gui;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.HierarchyEvent;
import java.util.function.Supplier;

/** Pastille « en ligne / hors ligne » avec un point lumineux qui pulse. */
final class PastilleStatut extends JComponent {

    private String texte = "";
    private Supplier<Color> couleur = Theme::texteDiscret;
    private boolean pulse;
    private final long debut = System.nanoTime();
    private final Timer minuteur = new Timer(33, e -> repaint());

    PastilleStatut() {
        setFont(Theme.police(Font.BOLD, 12.5f));
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                majMinuteur();
            }
        });
    }

    void setEtat(String texte, Supplier<Color> couleur, boolean pulse) {
        this.texte = texte;
        this.couleur = couleur;
        this.pulse = pulse;
        majMinuteur();
        revalidate();
        repaint();
    }

    private void majMinuteur() {
        if (pulse && isShowing()) {
            minuteur.start();
        } else {
            minuteur.stop();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(texte) + 40, 30);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        Color c = couleur.get();
        int h = getHeight();
        g.setColor(Theme.alpha(c, Theme.sombre() ? 35 : 25));
        g.fillRoundRect(0, 0, getWidth() - 1, h - 1, h, h);
        int cx = 16;
        int cy = h / 2;
        if (pulse) {
            double t = ((System.nanoTime() - debut) / 1e9) % 1.6 / 1.6;
            int r = (int) (4 + 8 * t);
            g.setColor(Theme.alpha(c, (int) (120 * (1 - t))));
            g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
        }
        g.setColor(c);
        g.fillOval(cx - 4, cy - 4, 8, 8);
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        g.drawString(texte, 28, (h + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
    }
}
