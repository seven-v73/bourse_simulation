package bourse.gui;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** Pastille de texte sur fond teinté (variation, type de titre...). */
final class Badge extends JComponent {

    private String texte = "";
    private Color couleur = Color.GRAY;

    Badge() {
        setFont(Theme.police(Font.BOLD, 12.5f));
    }

    void set(String texte, Color couleur) {
        boolean taille = !texte.equals(this.texte);
        this.texte = texte;
        this.couleur = couleur;
        if (taille) {
            revalidate();
        }
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(texte) + 20, fm.getHeight() + 8);
    }

    @Override
    protected void paintComponent(Graphics g) {
        peindre((Graphics2D) g, texte, couleur, getFont(), 0, 0, getWidth(), getHeight());
    }

    /** Dessine une pastille centrée verticalement dans le rectangle (réutilisé par les tableaux). */
    static void peindre(Graphics2D g0, String texte, Color c, Font police, int x, int y, int l, int h) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setFont(police);
        FontMetrics fm = g.getFontMetrics();
        int lp = Math.min(l, fm.stringWidth(texte) + 16);
        int hp = Math.min(h, fm.getHeight() + 6);
        int px = x + l - lp;
        int py = y + (h - hp) / 2;
        g.setColor(Theme.alpha(c, Theme.sombre() ? 40 : 28));
        g.fillRoundRect(px, py, lp, hp, hp, hp);
        g.setColor(c);
        g.drawString(texte, px + (lp - fm.stringWidth(texte)) / 2, py + (hp + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
    }
}
