package bourse.gui;

import bourse.commun.Evolution;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Courbe de la valeur totale du compte (liquidités + titres), échantillonnée par la
 * banque : axe des valeurs à gauche, heures en bas, réticule et bulle au survol.
 */
final class GraphiqueEvolution extends JComponent {

    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter HEURE_SEC = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final int GAUCHE = 64;
    private static final int BAS = 22;
    private static final int HAUT = 8;
    private static final int DROITE = 8;

    private Evolution evolution = new Evolution(new long[0], new double[0]);
    private int survol = -1;

    GraphiqueEvolution() {
        setPreferredSize(new Dimension(300, 200));
        MouseAdapter souris = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int n = evolution.taille();
                int l = getWidth() - GAUCHE - DROITE;
                int i = n < 2 || l <= 0 ? -1 : (int) Math.round((double) (e.getX() - GAUCHE) / l * (n - 1));
                i = i < 0 ? (n < 2 ? -1 : 0) : Math.min(n - 1, i);
                if (i != survol) {
                    survol = i;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                survol = -1;
                repaint();
            }
        };
        addMouseListener(souris);
        addMouseMotionListener(souris);
    }

    void setEvolution(Evolution e) {
        evolution = e == null ? new Evolution(new long[0], new double[0]) : e;
        if (survol >= evolution.taille()) {
            survol = -1;
        }
        repaint();
    }

    /** Variation depuis le premier point affiché (NaN s'il y a moins de deux points). */
    double variation() {
        int n = evolution.taille();
        return n < 2 ? Double.NaN : evolution.valeurs()[n - 1] - evolution.valeurs()[0];
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth();
        int h = getHeight();
        double[] v = evolution.valeurs();
        long[] t = evolution.instants();
        int n = v.length;
        g.setFont(Theme.police(Font.PLAIN, 11f));
        FontMetrics fm = g.getFontMetrics();

        if (n < 2) {
            g.setColor(Theme.texteDiscret());
            String s = "La courbe se construit : un point toutes les 10 secondes.";
            g.drawString(s, (w - fm.stringWidth(s)) / 2, h / 2);
            g.dispose();
            return;
        }

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double x : v) {
            min = Math.min(min, x);
            max = Math.max(max, x);
        }
        double marge = Math.max((max - min) * 0.12, Math.max(1, Math.abs(max) * 0.001));
        min -= marge;
        max += marge;
        int x0 = GAUCHE;
        int y0 = HAUT;
        int l = w - GAUCHE - DROITE;
        int hh = h - HAUT - BAS;
        if (l < 10 || hh < 10) {
            g.dispose();
            return;
        }

        // Grille et axe des valeurs.
        g.setStroke(new BasicStroke(1f));
        for (int k = 0; k <= 3; k++) {
            int y = y0 + hh * k / 3;
            double val = max - (max - min) * k / 3;
            g.setColor(Theme.grille());
            g.drawLine(x0, y, x0 + l, y);
            g.setColor(Theme.texteDiscret());
            String s = Ui.eurosCompact(val);
            g.drawString(s, x0 - 8 - fm.stringWidth(s), y + fm.getAscent() / 2 - 1);
        }
        // Heures : début, milieu, fin.
        g.setColor(Theme.texteDiscret());
        for (int k = 0; k <= 2; k++) {
            int i = (n - 1) * k / 2;
            String s = HEURE.format(Instant.ofEpochMilli(t[i]));
            int x = x0 + l * k / 2 - fm.stringWidth(s) / 2;
            x = Math.max(x0, Math.min(x0 + l - fm.stringWidth(s), x));
            g.drawString(s, x, h - 5);
        }

        Color c = Theme.couleur(v[n - 1] - v[0]);
        Path2D ligne = new Path2D.Double();
        for (int i = 0; i < n; i++) {
            double px = x0 + (double) l * i / (n - 1);
            double py = y0 + hh - (v[i] - min) / (max - min) * hh;
            if (i == 0) {
                ligne.moveTo(px, py);
            } else {
                ligne.lineTo(px, py);
            }
        }
        Path2D aire = new Path2D.Double(ligne);
        aire.lineTo(x0 + l, y0 + hh);
        aire.lineTo(x0, y0 + hh);
        aire.closePath();
        g.setPaint(new GradientPaint(0, y0, Theme.alpha(c, 64), 0, y0 + hh, Theme.alpha(c, 0)));
        g.fill(aire);
        g.setColor(c);
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(ligne);

        if (survol >= 0 && survol < n) {
            int px = (int) Math.round(x0 + (double) l * survol / (n - 1));
            int py = (int) Math.round(y0 + hh - (v[survol] - min) / (max - min) * hh);
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{3f, 3f}, 0f));
            g.setColor(Theme.alpha(Theme.texte(), 90));
            g.drawLine(px, y0, px, y0 + hh);
            g.setColor(c);
            g.fillOval(px - 4, py - 4, 8, 8);
            g.setColor(Theme.surface());
            g.fillOval(px - 2, py - 2, 4, 4);

            String l1 = Ui.euros(v[survol]);
            String l2 = HEURE_SEC.format(Instant.ofEpochMilli(t[survol]));
            Font gras = Theme.police(Font.BOLD, 12f);
            FontMetrics fg = g.getFontMetrics(gras);
            int bw = Math.max(fg.stringWidth(l1), fm.stringWidth(l2)) + 16;
            int bh = fg.getHeight() + fm.getHeight() + 8;
            int bx = px + 10 + bw > x0 + l ? px - 10 - bw : px + 10;
            int by = Math.max(y0, Math.min(y0 + hh - bh, py - bh / 2));
            g.setColor(Theme.surfaceSurvol());
            g.fillRoundRect(bx, by, bw, bh, 10, 10);
            g.setColor(Theme.bordure());
            g.drawRoundRect(bx, by, bw, bh, 10, 10);
            g.setColor(Theme.texte());
            g.setFont(gras);
            g.drawString(l1, bx + 8, by + 4 + fg.getAscent());
            g.setFont(Theme.police(Font.PLAIN, 11f));
            g.setColor(Theme.texteDiscret());
            g.drawString(l2, bx + 8, by + 4 + fg.getHeight() + fm.getAscent());
        }
        g.dispose();
    }
}
