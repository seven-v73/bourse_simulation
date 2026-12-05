package bourse.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;

/** Mini-courbe sans axes, pour les tableaux et les cartes. */
final class Sparkline {

    private Sparkline() {
    }

    /**
     * Dessine {@code points} dans le rectangle donné, colorée en vert si la série monte,
     * en rouge si elle baisse.
     */
    static void dessiner(Graphics2D g0, double[] points, int x, int y, int l, int h, boolean remplir) {
        if (points == null || points.length < 2 || l < 4 || h < 4) {
            return;
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double p : points) {
            min = Math.min(min, p);
            max = Math.max(max, p);
        }
        double etendue = Math.max(max - min, Math.abs(max) * 1e-4 + 1e-9);
        Color c = Theme.couleur(points[points.length - 1] - points[0]);
        Path2D ligne = new Path2D.Double();
        for (int i = 0; i < points.length; i++) {
            double px = x + (double) l * i / (points.length - 1);
            double py = y + h - 1 - (points[i] - min) / etendue * (h - 2);
            if (i == 0) {
                ligne.moveTo(px, py);
            } else {
                ligne.lineTo(px, py);
            }
        }
        if (remplir) {
            Path2D aire = new Path2D.Double(ligne);
            aire.lineTo(x + l, y + h);
            aire.lineTo(x, y + h);
            aire.closePath();
            g.setPaint(new GradientPaint(0, y, Theme.alpha(c, 70), 0, y + h, Theme.alpha(c, 0)));
            g.fill(aire);
        }
        g.setColor(c);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(ligne);
        g.dispose();
    }
}
