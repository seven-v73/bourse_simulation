package bourse.gui;

import bourse.commun.Composante;
import bourse.commun.Composantes;
import bourse.commun.InfluenceInfo;
import bourse.commun.Sens;
import bourse.serveur.Calendrier;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Évolution de chaque composante des portefeuilles d'un client (une courbe par ligne, en
 * base 100 ou en valeur), avec un marqueur à chaque intervention d'un gros porteur sur le
 * titre : triangle vers le haut pour un achat, vers le bas pour une vente. Au survol d'un
 * marqueur, la bulle indique le porteur, l'ordre et la variation de cours provoquée ;
 * ailleurs, la valeur de chaque courbe ce jour-là.
 */
final class GraphiqueComposantes extends JComponent {

    /** Nombre maximal de jours de bourse affichés. */
    static final int FENETRE = 260;

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE);
    private static final DateTimeFormatter JOUR_LONG = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.FRANCE);
    private static final int GAUCHE = 70;
    private static final int DROITE = 14;
    private static final int BAS = 24;

    /** Une courbe : la composante, sa couleur et ses valeurs affichées (alignées sur la fin). */
    private record Serie(Composante ligne, Color couleur, double[] valeurs, long pasDebut) {
        double valeur(long pas) {
            long i = pas - pasDebut;
            return i < 0 || i >= valeurs.length ? Double.NaN : valeurs[(int) i];
        }
    }

    /** Un marqueur dessiné, pour la détection du survol. */
    private record Marqueur(InfluenceInfo influence, Serie serie, int x, int y) {
    }

    private Composantes donnees;
    private String portefeuille;
    private boolean baseCent = true;
    private final List<Serie> series = new ArrayList<>();
    private final List<Marqueur> marqueurs = new ArrayList<>();
    private long pasMin;
    private long pasMax;
    private int sourisX = -1;
    private int sourisY = -1;

    GraphiqueComposantes() {
        setPreferredSize(new Dimension(500, 320));
        MouseAdapter souris = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                sourisX = e.getX();
                sourisY = e.getY();
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                sourisX = -1;
                repaint();
            }
        };
        addMouseListener(souris);
        addMouseMotionListener(souris);
    }

    void setDonnees(Composantes c) {
        donnees = c;
        recalculer();
    }

    /** Portefeuille affiché (null : tous). */
    void setPortefeuille(String nom) {
        portefeuille = nom;
        recalculer();
    }

    void setBaseCent(boolean b) {
        baseCent = b;
        recalculer();
    }

    /** Lignes affichées actuellement (après filtre). */
    List<Composante> lignesAffichees() {
        return series.stream().map(Serie::ligne).toList();
    }

    private void recalculer() {
        series.clear();
        if (donnees == null) {
            repaint();
            return;
        }
        pasMax = donnees.pasFin();
        pasMin = pasMax;
        int i = 0;
        for (Composante l : donnees.lignes()) {
            if (portefeuille != null && !portefeuille.equals(l.portefeuille())) {
                continue;
            }
            double[] cours = l.cours();
            if (cours == null || cours.length == 0) {
                continue;
            }
            int n = Math.min(cours.length, FENETRE);
            int decalage = cours.length - n;
            double[] v = new double[n];
            double reference = Double.NaN;
            for (int k = 0; k < n; k++) {
                double c = cours[decalage + k];
                if (Double.isNaN(reference) && c > 0) {
                    reference = c;
                }
                v[k] = baseCent ? (Double.isNaN(reference) ? Double.NaN : c / reference * 100) : c * l.quantite();
            }
            long debut = pasMax - n + 1;
            pasMin = Math.min(pasMin, debut);
            series.add(new Serie(l, Theme.paletteCategorie(i++), v, debut));
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth();
        int h = getHeight();
        g.setFont(Theme.police(Font.PLAIN, 11f));
        FontMetrics fm = g.getFontMetrics();
        marqueurs.clear();

        if (donnees == null || series.isEmpty()) {
            g.setColor(Theme.texteDiscret());
            String s = donnees == null ? "Chargement des composantes…"
                    : "Aucune ligne dans ce portefeuille : achetez des titres pour suivre leur évolution.";
            g.drawString(s, (w - fm.stringWidth(s)) / 2, h / 2);
            g.dispose();
            return;
        }

        // Légende : une pastille par courbe, sur une ou plusieurs lignes.
        int yLegende = 4;
        int xLegende = GAUCHE;
        int hauteurLigne = fm.getHeight() + 4;
        Font legende = Theme.police(Font.BOLD, 11.5f);
        FontMetrics fl = g.getFontMetrics(legende);
        g.setFont(legende);
        for (Serie s : series) {
            String texte = s.ligne().code() + (portefeuille == null && plusieursPortefeuilles() ? " · " + s.ligne().portefeuille() : "");
            int lt = 14 + fl.stringWidth(texte) + 16;
            if (xLegende + lt > w - DROITE && xLegende > GAUCHE) {
                xLegende = GAUCHE;
                yLegende += hauteurLigne;
            }
            g.setColor(s.couleur());
            g.fillRoundRect(xLegende, yLegende + (hauteurLigne - 8) / 2, 10, 8, 4, 4);
            g.setColor(Theme.texte());
            g.drawString(texte, xLegende + 14, yLegende + (hauteurLigne + fl.getAscent() - fl.getDescent()) / 2);
            xLegende += lt;
        }
        g.setFont(Theme.police(Font.PLAIN, 11f));
        int haut = yLegende + hauteurLigne + 10;

        int x0 = GAUCHE;
        int y0 = haut;
        int l = w - GAUCHE - DROITE;
        int hh = h - haut - BAS;
        if (l < 20 || hh < 20) {
            g.dispose();
            return;
        }

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (Serie s : series) {
            for (double v : s.valeurs()) {
                if (!Double.isNaN(v)) {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
        }
        if (min > max) {
            g.dispose();
            return;
        }
        double marge = Math.max((max - min) * 0.08, Math.max(0.5, Math.abs(max) * 0.002));
        min -= marge;
        max += marge;
        long etendue = Math.max(1, pasMax - pasMin);

        // Grille, axe des valeurs, ligne de base 100.
        g.setStroke(new BasicStroke(1f));
        for (int k = 0; k <= 4; k++) {
            int y = y0 + hh * k / 4;
            double val = max - (max - min) * k / 4;
            g.setColor(Theme.grille());
            g.drawLine(x0, y, x0 + l, y);
            g.setColor(Theme.texteDiscret());
            String s = baseCent ? String.format(Locale.FRANCE, "%.1f", val) : Ui.eurosCompact(val);
            g.drawString(s, x0 - 8 - fm.stringWidth(s), y + fm.getAscent() / 2 - 1);
        }
        if (baseCent && min < 100 && max > 100) {
            int y = yPour(100, min, max, y0, hh);
            g.setColor(Theme.alpha(Theme.texte(), 70));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{4f, 4f}, 0f));
            g.drawLine(x0, y, x0 + l, y);
            g.setStroke(new BasicStroke(1f));
        }
        // Jours de bourse simulés.
        g.setColor(Theme.texteDiscret());
        for (int k = 0; k <= 4; k++) {
            long pas = pasMin + etendue * k / 4;
            String s = JOUR.format(Calendrier.date(pas));
            int x = xPour(pas, x0, l, etendue) - fm.stringWidth(s) / 2;
            x = Math.max(x0, Math.min(x0 + l - fm.stringWidth(s), x));
            g.drawString(s, x, h - 6);
        }

        // Courbes.
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (Serie s : series) {
            Path2D trace = new Path2D.Double();
            boolean commence = false;
            for (int k = 0; k < s.valeurs().length; k++) {
                double v = s.valeurs()[k];
                if (Double.isNaN(v)) {
                    continue;
                }
                double px = x0 + (double) l * (s.pasDebut() + k - pasMin) / etendue;
                double py = y0 + hh - (v - min) / (max - min) * hh;
                if (!commence) {
                    trace.moveTo(px, py);
                    commence = true;
                } else {
                    trace.lineTo(px, py);
                }
            }
            g.setColor(s.couleur());
            g.draw(trace);
        }

        // Interventions des gros porteurs sur les titres affichés.
        for (InfluenceInfo inf : donnees.influences()) {
            if (inf.pas() < pasMin || inf.pas() > pasMax) {
                continue;
            }
            for (Serie s : series) {
                if (!s.ligne().code().equals(inf.code())) {
                    continue;
                }
                double v = s.valeur(inf.pas());
                if (Double.isNaN(v)) {
                    continue;
                }
                int px = xPour(inf.pas(), x0, l, etendue);
                int py = yPour(v, min, max, y0, hh);
                marqueurs.add(new Marqueur(inf, s, px, py));
            }
        }
        Marqueur survole = null;
        if (sourisX >= 0) {
            double meilleure = 9 * 9;
            for (Marqueur m : marqueurs) {
                double d = Math.pow(m.x() - sourisX, 2) + Math.pow(m.y() - sourisY, 2);
                if (d <= meilleure) {
                    meilleure = d;
                    survole = m;
                }
            }
        }
        for (Marqueur m : marqueurs) {
            dessinerMarqueur(g, m, m == survole);
        }

        if (survole != null) {
            InfluenceInfo inf = survole.influence();
            List<String> lignes = new ArrayList<>();
            lignes.add(inf.porteur());
            lignes.add((inf.sens() == Sens.ACHAT ? "Achat de " : "Vente de ") + Ui.entier(inf.quantite()) + " " + inf.code());
            lignes.add(Ui.euros(inf.coursAvant()) + " → " + Ui.euros(inf.coursApres())
                    + "  (" + Ui.pourcent(inf.variationPourcent()) + ")");
            lignes.add(inf.date() != null ? inf.date() : JOUR_LONG.format(Calendrier.date(inf.pas())));
            bulle(g, survole.x(), survole.y(), lignes, inf.sens() == Sens.ACHAT ? Theme.hausse() : Theme.baisse(),
                    x0, y0, l, hh);
        } else if (sourisX >= x0 && sourisX <= x0 + l && sourisY >= y0 && sourisY <= y0 + hh) {
            long pas = pasMin + Math.round((double) (sourisX - x0) / l * etendue);
            int px = xPour(pas, x0, l, etendue);
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{3f, 3f}, 0f));
            g.setColor(Theme.alpha(Theme.texte(), 90));
            g.drawLine(px, y0, px, y0 + hh);
            List<String> lignes = new ArrayList<>();
            lignes.add(JOUR_LONG.format(Calendrier.date(pas)));
            for (Serie s : series) {
                double v = s.valeur(pas);
                if (Double.isNaN(v)) {
                    continue;
                }
                g.setColor(s.couleur());
                int py = yPour(v, min, max, y0, hh);
                g.fillOval(px - 3, py - 3, 7, 7);
                if (lignes.size() <= 10) {
                    lignes.add(s.ligne().code() + "  " + (baseCent ? String.format(Locale.FRANCE, "%.1f", v) : Ui.euros(v)));
                }
            }
            bulle(g, px, sourisY, lignes, null, x0, y0, l, hh);
        }
        g.dispose();
    }

    private boolean plusieursPortefeuilles() {
        return series.stream().map(s -> s.ligne().portefeuille()).distinct().count() > 1;
    }

    private int xPour(long pas, int x0, int l, long etendue) {
        return (int) Math.round(x0 + (double) l * (pas - pasMin) / etendue);
    }

    private static int yPour(double v, double min, double max, int y0, int hh) {
        return (int) Math.round(y0 + hh - (v - min) / (max - min) * hh);
    }

    private static void dessinerMarqueur(Graphics2D g, Marqueur m, boolean survol) {
        boolean achat = m.influence().sens() == Sens.ACHAT;
        Color c = achat ? Theme.hausse() : Theme.baisse();
        int r = survol ? 7 : 5;
        int x = m.x();
        int y = achat ? m.y() + r + 3 : m.y() - r - 3; // sous la courbe pour un achat, au-dessus pour une vente
        Polygon p = new Polygon();
        if (achat) {
            p.addPoint(x, y - r);
            p.addPoint(x - r, y + r);
            p.addPoint(x + r, y + r);
        } else {
            p.addPoint(x, y + r);
            p.addPoint(x - r, y - r);
            p.addPoint(x + r, y - r);
        }
        g.setColor(Theme.surface());
        g.setStroke(new BasicStroke(2f));
        g.draw(p);
        g.setColor(c);
        g.fill(p);
        if (survol) {
            g.setColor(Theme.alpha(c, 60));
            g.fillOval(m.x() - 6, m.y() - 6, 12, 12);
        }
        g.setColor(m.serie().couleur());
        g.fillOval(m.x() - 3, m.y() - 3, 6, 6);
    }

    /** Bulle d'information près du point (x, y), maintenue dans la zone du graphique. */
    private static void bulle(Graphics2D g, int x, int y, List<String> lignes, Color teinte, int x0, int y0, int l, int hh) {
        Font gras = Theme.police(Font.BOLD, 12f);
        Font normal = Theme.police(Font.PLAIN, 11.5f);
        FontMetrics fg = g.getFontMetrics(gras);
        FontMetrics fn = g.getFontMetrics(normal);
        int bw = 0;
        for (int i = 0; i < lignes.size(); i++) {
            bw = Math.max(bw, (i == 0 ? fg : fn).stringWidth(lignes.get(i)));
        }
        bw += 18;
        int bh = fg.getHeight() + (lignes.size() - 1) * fn.getHeight() + 10;
        int bx = x + 12 + bw > x0 + l ? x - 12 - bw : x + 12;
        int by = Math.max(y0, Math.min(y0 + hh - bh, y - bh / 2));
        g.setStroke(new BasicStroke(1f));
        g.setColor(Theme.surfaceSurvol());
        g.fillRoundRect(bx, by, bw, bh, 10, 10);
        g.setColor(teinte != null ? Theme.alpha(teinte, 160) : Theme.bordure());
        g.drawRoundRect(bx, by, bw, bh, 10, 10);
        int yy = by + 5 + fg.getAscent();
        g.setFont(gras);
        g.setColor(Theme.texte());
        g.drawString(lignes.get(0), bx + 9, yy);
        g.setFont(normal);
        yy += fg.getDescent();
        for (int i = 1; i < lignes.size(); i++) {
            yy += fn.getAscent();
            g.setColor(i == 1 && teinte != null ? teinte : Theme.texteDiscret());
            g.drawString(lignes.get(i), bx + 9, yy);
            yy += fn.getDescent() + fn.getLeading();
        }
    }
}
