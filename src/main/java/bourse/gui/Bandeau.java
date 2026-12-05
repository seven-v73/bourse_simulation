package bourse.gui;

import bourse.commun.InfoTitre;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/** Bandeau défilant des cours, façon salle de marché. Se met en pause au survol. */
final class Bandeau extends JComponent {

    private static final double VITESSE = 45; // pixels par seconde

    private List<InfoTitre> titres = List.of();
    private double decalage;
    private long derniere = System.nanoTime();
    private boolean pause;
    private final Timer minuteur;

    Bandeau() {
        setFont(Theme.police(Font.PLAIN, 13f));
        minuteur = new Timer(Anim.IMAGE_MS, e -> avancer());
        minuteur.setCoalesce(true);
        // Ne tourne que lorsque le bandeau est affiché.
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    derniere = System.nanoTime();
                    minuteur.start();
                } else {
                    minuteur.stop();
                }
            }
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                pause = true;
            }

            @Override
            public void mouseExited(MouseEvent e) {
                pause = false;
            }
        });
    }

    void mettreAJour(List<InfoTitre> nouveaux) {
        titres = nouveaux;
    }

    private void avancer() {
        long maintenant = System.nanoTime();
        double dt = (maintenant - derniere) / 1e9;
        derniere = maintenant;
        if (!pause) {
            decalage += VITESSE * dt;
            repaint();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(400, 36);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setColor(Theme.laterale());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Theme.bordure());
        g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
        if (titres.isEmpty()) {
            g.dispose();
            return;
        }
        Font gras = Theme.police(Font.BOLD, 13f);
        Font normal = getFont();
        FontMetrics fmG = g.getFontMetrics(gras);
        FontMetrics fmN = g.getFontMetrics(normal);
        int base = (getHeight() + fmN.getAscent() - fmN.getDescent()) / 2;

        // Largeur d'un cycle complet.
        int[] largeurs = new int[titres.size()];
        int cycle = 0;
        for (int i = 0; i < titres.size(); i++) {
            InfoTitre t = titres.get(i);
            largeurs[i] = fmG.stringWidth(t.code()) + 8 + fmN.stringWidth(Ui.euros(t.cours())) + 8
                    + fmN.stringWidth("▲ " + Ui.pourcent(t.variation())) + 36;
            cycle += largeurs[i];
        }
        double x = -(decalage % cycle);
        while (x < getWidth()) {
            for (int i = 0; i < titres.size() && x < getWidth(); i++) {
                InfoTitre t = titres.get(i);
                if (x + largeurs[i] > 0) {
                    int px = (int) x;
                    g.setFont(gras);
                    g.setColor(Theme.texte());
                    g.drawString(t.code(), px, base);
                    px += fmG.stringWidth(t.code()) + 8;
                    g.setFont(normal);
                    g.setColor(Theme.texteDiscret());
                    g.drawString(Ui.euros(t.cours()), px, base);
                    px += fmN.stringWidth(Ui.euros(t.cours())) + 8;
                    double v = t.variation();
                    g.setColor(Theme.couleur(v));
                    g.drawString((v >= 0 ? "▲ " : "▼ ") + Ui.pourcent(v), px, base);
                    px += fmN.stringWidth("▲ " + Ui.pourcent(v)) + 17;
                    g.setColor(Theme.bordure());
                    g.fillOval(px, getHeight() / 2 - 2, 4, 4);
                }
                x += largeurs[i];
            }
        }
        // Fondu sur les bords.
        int f = 40;
        g.setPaint(new GradientPaint(0, 0, Theme.laterale(), f, 0, Theme.alpha(Theme.laterale(), 0)));
        g.fillRect(0, 0, f, getHeight() - 1);
        g.setPaint(new GradientPaint(getWidth() - f, 0, Theme.alpha(Theme.laterale(), 0), getWidth(), 0, Theme.laterale()));
        g.fillRect(getWidth() - f, 0, f, getHeight() - 1);
        g.dispose();
    }
}
