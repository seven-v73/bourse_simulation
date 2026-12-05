package bourse.gui;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Anneau de répartition animé, avec légende. Les segments glissent vers leurs
 * nouvelles proportions ; survoler un segment ou une ligne de légende le met en avant.
 */
final class Donut extends JComponent {

    private final Map<String, Double> cibles = new LinkedHashMap<>();
    private final Map<String, Double> affichees = new LinkedHashMap<>();
    private final Map<String, Integer> couleurs = new LinkedHashMap<>();
    private String survole;
    private Timer animation;
    private String libelleCentre = "Titres";

    Donut() {
        setPreferredSize(new Dimension(320, 220));
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                String s = segmentSous(e.getX(), e.getY());
                if (!java.util.Objects.equals(s, survole)) {
                    survole = s;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                survole = null;
                repaint();
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    void setLibelleCentre(String s) {
        libelleCentre = s;
    }

    void setValeurs(Map<String, Double> valeurs) {
        cibles.clear();
        cibles.putAll(valeurs);
        for (String k : valeurs.keySet()) {
            couleurs.computeIfAbsent(k, c -> couleurs.size());
            affichees.putIfAbsent(k, 0.0);
        }
        Map<String, Double> depart = new LinkedHashMap<>(affichees);
        if (animation != null) {
            animation.stop();
        }
        animation = Anim.animer(600, t -> {
            for (String k : new ArrayList<>(affichees.keySet())) {
                double a = depart.getOrDefault(k, 0.0);
                double b = cibles.getOrDefault(k, 0.0);
                affichees.put(k, Anim.lerp(a, b, t));
            }
            repaint();
        }, () -> affichees.keySet().removeIf(k -> !cibles.containsKey(k)));
    }

    private int diametre() {
        return Math.max(40, Math.min(getHeight() - 20, getWidth() / 2 - 10));
    }

    private String segmentSous(int x, int y) {
        int d = diametre();
        int cx = 10 + d / 2;
        int cy = getHeight() / 2;
        double dx = x - cx;
        double dy = y - cy;
        double r = Math.hypot(dx, dy);
        if (r >= d / 2.0 - 22 && r <= d / 2.0 + 4) {
            double angle = Math.toDegrees(Math.atan2(-dy, dx));
            double depuisHaut = ((90 - angle) % 360 + 360) % 360;
            double total = total();
            double cumul = 0;
            for (Map.Entry<String, Double> e : affichees.entrySet()) {
                double ext = total == 0 ? 0 : e.getValue() / total * 360;
                if (depuisHaut >= cumul && depuisHaut < cumul + ext) {
                    return e.getKey();
                }
                cumul += ext;
            }
        }
        // Légende
        int lx = 10 + d + 24;
        if (x >= lx) {
            int i = (y - legendeY()) / 22;
            List<String> cles = new ArrayList<>(affichees.keySet());
            if (i >= 0 && i < cles.size()) {
                return cles.get(i);
            }
        }
        return null;
    }

    private int legendeY() {
        return getHeight() / 2 - affichees.size() * 11;
    }

    private double total() {
        return affichees.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        int d = diametre();
        int x0 = 10;
        int y0 = getHeight() / 2 - d / 2;
        double total = total();
        int epaisseur = 20;

        g.setStroke(new BasicStroke(epaisseur, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(Theme.grille());
        g.draw(new Arc2D.Double(x0 + epaisseur / 2.0, y0 + epaisseur / 2.0, d - epaisseur, d - epaisseur, 0, 360, Arc2D.OPEN));
        double debut = 90;
        for (Map.Entry<String, Double> e : affichees.entrySet()) {
            double ext = total == 0 ? 0 : e.getValue() / total * 360;
            if (ext <= 0.01) {
                continue;
            }
            boolean enAvant = e.getKey().equals(survole);
            Color c = Theme.paletteCategorie(couleurs.get(e.getKey()));
            if (survole != null && !enAvant) {
                c = Theme.alpha(c, 90);
            }
            g.setColor(c);
            int ep = enAvant ? epaisseur + 6 : epaisseur;
            g.setStroke(new BasicStroke(ep, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            double gap = Math.min(1.2, ext / 4);
            g.draw(new Arc2D.Double(x0 + epaisseur / 2.0, y0 + epaisseur / 2.0, d - epaisseur, d - epaisseur,
                    debut - gap / 2, -(ext - gap), Arc2D.OPEN));
            debut -= ext;
        }

        // Centre : élément survolé ou nombre de lignes.
        int cx = x0 + d / 2;
        int cy = getHeight() / 2;
        String haut;
        String bas;
        if (survole != null && total > 0) {
            haut = String.format(java.util.Locale.FRANCE, "%.1f %%", affichees.getOrDefault(survole, 0.0) / total * 100);
            bas = survole;
        } else {
            haut = String.valueOf(cibles.size());
            bas = libelleCentre;
        }
        g.setFont(Theme.chiffres(20f));
        g.setColor(Theme.texte());
        FontMetrics fm = g.getFontMetrics();
        g.drawString(haut, cx - fm.stringWidth(haut) / 2, cy + 2);
        g.setFont(Theme.police(Font.PLAIN, 11.5f));
        g.setColor(Theme.texteDiscret());
        fm = g.getFontMetrics();
        g.drawString(bas, cx - fm.stringWidth(bas) / 2, cy + 18);

        // Légende
        int lx = x0 + d + 24;
        int ly = legendeY();
        g.setFont(Theme.police(Font.PLAIN, 12.5f));
        fm = g.getFontMetrics();
        int i = 0;
        for (Map.Entry<String, Double> e : affichees.entrySet()) {
            if (!cibles.containsKey(e.getKey())) {
                continue;
            }
            int y = ly + i * 22;
            Color c = Theme.paletteCategorie(couleurs.get(e.getKey()));
            g.setColor(c);
            g.fillRoundRect(lx, y + 5, 10, 10, 4, 4);
            g.setColor(e.getKey().equals(survole) ? Theme.texte() : Theme.texteDiscret());
            g.drawString(e.getKey(), lx + 18, y + 14);
            String pct = total == 0 ? "" : String.format(java.util.Locale.FRANCE, "%.1f %%", e.getValue() / total * 100);
            g.setColor(Theme.texte());
            g.drawString(pct, getWidth() - 10 - fm.stringWidth(pct), y + 14);
            i++;
        }
        g.dispose();
    }
}
