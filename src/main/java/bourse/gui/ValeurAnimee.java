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
import java.util.function.DoubleFunction;
import java.util.function.DoubleUnaryOperator;

/**
 * Nombre qui « défile » jusqu'à sa nouvelle valeur, avec un bref éclat vert ou rouge
 * selon le sens de la variation.
 */
final class ValeurAnimee extends JComponent {

    private final DoubleFunction<String> format;
    private DoubleUnaryOperator couleurSelonValeur;
    private double affichee = Double.NaN;
    private double cible = Double.NaN;
    private double eclat;
    private int sensEclat;
    private Timer animation;

    ValeurAnimee(DoubleFunction<String> format, float taille) {
        this.format = format;
        setFont(Theme.chiffres(taille));
    }

    /** Colore la valeur selon son signe (plus-values, variations). */
    ValeurAnimee coloreeSelonSigne() {
        couleurSelonValeur = v -> v;
        return this;
    }

    /** Oublie la valeur courante : la prochaine s'affichera sans animation. */
    void reinitialiser() {
        if (animation != null) {
            animation.stop();
        }
        affichee = Double.NaN;
        cible = Double.NaN;
        eclat = 0;
        repaint();
    }

    void setValeur(double v) {
        if (Double.isNaN(v)) {
            reinitialiser();
            return;
        }
        if (Double.isNaN(cible)) {
            affichee = v;
            cible = v;
            revalidate();
            repaint();
            return;
        }
        if (Math.abs(v - cible) < 1e-9) {
            return;
        }
        sensEclat = v > cible ? 1 : -1;
        double depart = affichee;
        cible = v;
        if (animation != null) {
            animation.stop();
        }
        animation = Anim.animer(650, t -> {
            affichee = Anim.lerp(depart, v, t);
            eclat = 1 - t;
            repaint();
        }, () -> {
            eclat = 0;
            revalidate();
            repaint();
        });
    }

    private String texte() {
        return Double.isNaN(affichee) ? "—" : format.apply(affichee);
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        String t = Double.isNaN(cible) ? "—" : format.apply(cible);
        return new Dimension(fm.stringWidth(t) + 8, fm.getHeight() + 2);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(getFont());
        Color base = couleurSelonValeur != null && !Double.isNaN(cible)
                ? Theme.couleur(couleurSelonValeur.applyAsDouble(cible))
                : Theme.texte();
        Color c = base;
        if (eclat > 0) {
            Color e = sensEclat > 0 ? Theme.hausse() : Theme.baisse();
            c = melange(base, e, eclat);
            // Halo discret derrière le nombre pendant l'éclat.
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.alpha(e, (int) (26 * eclat)));
            g.fillRoundRect(0, 0, fm.stringWidth(texte()) + 8, getHeight(), 8, 8);
        }
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(texte(), 4, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        g.dispose();
    }

    static Color melange(Color a, Color b, double t) {
        return new Color(
                (int) Anim.lerp(a.getRed(), b.getRed(), t),
                (int) Anim.lerp(a.getGreen(), b.getGreen(), t),
                (int) Anim.lerp(a.getBlue(), b.getBlue(), t));
    }

    @Override
    public void setFont(Font f) {
        super.setFont(f);
        revalidate();
    }
}
