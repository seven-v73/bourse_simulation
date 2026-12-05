package bourse.gui;

import bourse.commun.InfoTitre;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Graphique du cours d'un titre : en-tête (nom, cours animé, variation) et courbe
 * qui défile en douceur à chaque nouveau point, avec réticule au survol.
 */
final class GraphiqueCours extends Surface {

    private final HistoriqueCours historique;
    private final JLabel titre = new JLabel("—");
    private final JLabel sousTitre = new JLabel(" ");
    private final ValeurAnimee prix = new ValeurAnimee(Ui::euros, 22f);
    private final Badge variation = new Badge();
    private final Courbe courbe = new Courbe();
    private String code;

    GraphiqueCours(HistoriqueCours historique) {
        super(new BorderLayout(0, 8));
        this.historique = historique;
        titre.setFont(Theme.police(Font.BOLD, 16f));
        sousTitre.setFont(Theme.police(Font.PLAIN, 12.5f));
        sousTitre.putClientProperty("FlatLaf.style", "foreground: $Label.disabledForeground");

        JPanel gauche = new JPanel(new BorderLayout());
        gauche.setOpaque(false);
        gauche.add(titre, BorderLayout.NORTH);
        gauche.add(sousTitre, BorderLayout.SOUTH);
        JPanel droite = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        droite.setOpaque(false);
        droite.add(prix);
        droite.add(variation);
        JPanel entete = new JPanel(new BorderLayout());
        entete.setOpaque(false);
        entete.add(gauche, BorderLayout.WEST);
        entete.add(droite, BorderLayout.EAST);
        add(entete, BorderLayout.NORTH);
        add(courbe, BorderLayout.CENTER);
    }

    void selectionner(String nouveau) {
        if (nouveau == null || nouveau.equals(code)) {
            return;
        }
        code = nouveau;
        prix.reinitialiser();
        courbe.reinitialiser();
        rafraichir();
    }

    String selection() {
        return code;
    }

    /** À appeler après chaque mise à jour de l'historique. */
    void rafraichir() {
        if (code == null) {
            return;
        }
        InfoTitre info = historique.info(code);
        if (info != null) {
            titre.setText(info.code());
            sousTitre.setText(info.libelle() + "  ·  " + info.type().libelle());
            prix.setValeur(info.cours());
            double v = info.variation();
            variation.set((v >= 0 ? "▲ " : "▼ ") + Ui.pourcent(v), Theme.couleur(v));
            courbe.ouverture = info.coursOuverture();
        }
        courbe.nouveauxPoints(historique.points(code));
    }

    /** La zone de tracé proprement dite. */
    private final class Courbe extends JComponent {

        private double[] points = new double[0];
        private double ouverture = Double.NaN;
        private double progression = 1;
        private long debutProgression;
        private double yMin = Double.NaN;
        private double yMax = Double.NaN;
        private int survolX = -1;
        private Timer animation;

        Courbe() {
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    survolX = e.getX();
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    survolX = -1;
                    repaint();
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        void reinitialiser() {
            points = new double[0];
            yMin = Double.NaN;
            yMax = Double.NaN;
            progression = 1;
        }

        void nouveauxPoints(double[] nouveaux) {
            boolean ajout = points.length > 0 && nouveaux.length > 0
                    && (nouveaux.length != points.length || nouveaux[nouveaux.length - 1] != points[points.length - 1]);
            points = nouveaux;
            if (Double.isNaN(yMin)) {
                double[] c = cibleEchelle();
                yMin = c[0];
                yMax = c[1];
            }
            if (ajout) {
                progression = 0;
                debutProgression = System.nanoTime();
            }
            demarrer();
        }

        private double[] cibleEchelle() {
            double min = Double.isNaN(ouverture) ? Double.MAX_VALUE : ouverture;
            double max = Double.isNaN(ouverture) ? -Double.MAX_VALUE : ouverture;
            for (double p : points) {
                min = Math.min(min, p);
                max = Math.max(max, p);
            }
            if (min > max) {
                return new double[]{0, 1};
            }
            double marge = Math.max((max - min) * 0.12, Math.abs(max) * 0.002);
            return new double[]{min - marge, max + marge};
        }

        /** Une seule boucle d'animation : défilement + ajustement de l'échelle. */
        private void demarrer() {
            if (animation != null && animation.isRunning()) {
                return;
            }
            animation = new Timer(Anim.IMAGE_MS, e -> {
                double[] c = cibleEchelle();
                yMin = Anim.lerp(yMin, c[0], 0.12);
                yMax = Anim.lerp(yMax, c[1], 0.12);
                if (progression < 1) {
                    progression = Math.min(1, (System.nanoTime() - debutProgression) / 1e6 / 450);
                }
                repaint();
                double tol = (c[1] - c[0]) * 0.002;
                if (progression >= 1 && Math.abs(yMin - c[0]) < tol && Math.abs(yMax - c[1]) < tol) {
                    yMin = c[0];
                    yMax = c[1];
                    ((Timer) e.getSource()).stop();
                }
            });
            animation.setCoalesce(true);
            animation.start();
        }

        private double y(double v, int haut, int bas) {
            return bas - (v - yMin) / (yMax - yMin) * (bas - haut);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            int gauche = 4;
            int droite = getWidth() - 78;
            int haut = 8;
            int bas = getHeight() - 8;
            if (droite - gauche < 40 || bas - haut < 30 || Double.isNaN(yMin)) {
                g.dispose();
                return;
            }

            // Grille horizontale et graduations.
            g.setFont(Theme.police(Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i <= 4; i++) {
                int yy = haut + (bas - haut) * i / 4;
                g.setColor(Theme.grille());
                g.drawLine(gauche, yy, droite, yy);
                g.setColor(Theme.texteDiscret());
                g.drawString(Ui.euros(yMax - (yMax - yMin) * i / 4), droite + 10, yy + fm.getAscent() / 2 - 1);
            }

            int n = points.length;
            if (n < 2) {
                g.dispose();
                return;
            }
            // Tant que l'historique est court, il occupe toute la largeur.
            double pas = (double) (droite - gauche) / (Math.min(HistoriqueCours.POINTS_MAX, Math.max(n, 60)) - 1);
            double glissement = (1 - progression) * pas;
            Color teinte = Double.isNaN(ouverture) ? Theme.accent() : Theme.couleur(points[n - 1] - ouverture);
            if (Math.abs(points[n - 1] - ouverture) < 1e-9) {
                teinte = Theme.accent();
            }

            // Référence : cours d'ouverture.
            if (!Double.isNaN(ouverture)) {
                int yr = (int) Math.round(y(ouverture, haut, bas));
                g.setColor(Theme.texteDiscret());
                g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{3f, 5f}, 0f));
                g.drawLine(gauche, yr, droite, yr);
            }

            Path2D ligne = new Path2D.Double();
            double xFin = droite;
            double yFin = 0;
            for (int i = 0; i < n; i++) {
                double px = droite - (n - 1 - i) * pas + glissement;
                double valeur = points[i];
                if (i == n - 1 && progression < 1) {
                    // Le dernier segment « pousse » jusqu'à sa valeur.
                    valeur = Anim.lerp(points[n - 2], points[n - 1], Anim.easeOutCubic(progression));
                }
                double py = y(valeur, haut, bas);
                if (i == 0) {
                    ligne.moveTo(px, py);
                } else {
                    ligne.lineTo(px, py);
                }
                xFin = px;
                yFin = py;
            }
            Shape clip = g.getClip();
            g.clip(new RoundRectangle2D.Double(gauche, 0, droite - gauche + 6, getHeight(), 0, 0));
            Path2D aire = new Path2D.Double(ligne);
            aire.lineTo(xFin, bas);
            aire.lineTo(droite - (n - 1) * pas + glissement, bas);
            aire.closePath();
            g.setPaint(new GradientPaint(0, haut, Theme.alpha(teinte, Theme.sombre() ? 90 : 70), 0, bas, Theme.alpha(teinte, 0)));
            g.fill(aire);
            g.setColor(teinte);
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(ligne);
            g.setClip(clip);

            // Dernier point : anneau lumineux.
            g.setColor(Theme.alpha(teinte, 60));
            g.fillOval((int) xFin - 8, (int) yFin - 8, 16, 16);
            g.setColor(teinte);
            g.fillOval((int) xFin - 4, (int) yFin - 4, 8, 8);

            // Étiquette du dernier cours sur l'axe.
            String dernier = Ui.euros(points[n - 1]);
            g.setFont(Theme.police(Font.BOLD, 11.5f));
            fm = g.getFontMetrics();
            int ey = (int) yFin - 10;
            g.setColor(teinte);
            g.fillRoundRect(droite + 4, ey, fm.stringWidth(dernier) + 12, 20, 8, 8);
            g.setColor(Color.WHITE);
            g.drawString(dernier, droite + 10, ey + 14);

            // Réticule au survol.
            if (survolX >= gauche && survolX <= droite) {
                int i = n - 1 - (int) Math.round((droite + glissement - survolX) / pas);
                if (i >= 0 && i < n) {
                    double px = droite - (n - 1 - i) * pas + glissement;
                    double py = y(points[i], haut, bas);
                    g.setColor(Theme.alpha(Theme.texte(), 70));
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{2f, 3f}, 0f));
                    g.drawLine((int) px, haut, (int) px, bas);
                    g.drawLine(gauche, (int) py, droite, (int) py);
                    g.setColor(Theme.surface());
                    g.fillOval((int) px - 6, (int) py - 6, 12, 12);
                    g.setColor(teinte);
                    g.setStroke(new BasicStroke(2.5f));
                    g.drawOval((int) px - 5, (int) py - 5, 10, 10);

                    String l1 = Ui.euros(points[i]);
                    String l2 = Double.isNaN(ouverture) ? "" : Ui.pourcent((points[i] / ouverture - 1) * 100) + " vs ouverture";
                    g.setFont(Theme.police(Font.BOLD, 13f));
                    FontMetrics f1 = g.getFontMetrics();
                    FontMetrics f2 = g.getFontMetrics(Theme.police(Font.PLAIN, 11.5f));
                    int lb = Math.max(f1.stringWidth(l1), f2.stringWidth(l2)) + 20;
                    int bx = (int) px + 12;
                    if (bx + lb > droite) {
                        bx = (int) px - 12 - lb;
                    }
                    int by = Math.max(haut, Math.min(bas - 46, (int) py - 23));
                    g.setColor(new Color(0, 0, 0, 50));
                    g.fillRoundRect(bx + 1, by + 2, lb, 46, 10, 10);
                    g.setColor(Theme.surfaceSurvol());
                    g.fillRoundRect(bx, by, lb, 46, 10, 10);
                    g.setColor(Theme.bordure());
                    g.drawRoundRect(bx, by, lb, 46, 10, 10);
                    g.setColor(Theme.texte());
                    g.drawString(l1, bx + 10, by + 19);
                    g.setFont(Theme.police(Font.PLAIN, 11.5f));
                    g.setColor(Double.isNaN(ouverture) ? Theme.texteDiscret() : Theme.couleur(points[i] - ouverture));
                    g.drawString(l2, bx + 10, by + 36);
                }
            }
            g.dispose();
        }
    }
}
