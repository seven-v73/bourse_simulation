package bourse.gui;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;

/**
 * Indicateur clé : pastille d'icône et libellé, grand nombre animé, ligne de détail,
 * et mini-courbe (en haut à droite) de l'évolution depuis l'ouverture de la fenêtre.
 */
final class CarteKpi extends Surface {

    private static final int POINTS = 120;

    private final ValeurAnimee valeur;
    private final JLabel detail = new JLabel(" ");
    private final Deque<Double> serie = new ArrayDeque<>();
    private final boolean avecCourbe;

    CarteKpi(String libelle, String icone, Supplier<Color> teinte, DoubleFunction<String> format, boolean avecCourbe) {
        super(new BorderLayout(0, 6));
        this.avecCourbe = avecCourbe;
        valeur = new ValeurAnimee(format, 21f);

        JComponent pastille = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = teinte.get();
                g.setColor(Theme.alpha(c, Theme.sombre() ? 45 : 30));
                g.fillRoundRect(0, 0, 30, 30, 10, 10);
                Theme.icone(icone, 16, c).paintIcon(this, g, 7, 7);
                g.dispose();
            }

            @Override
            public Dimension getPreferredSize() {
                return new Dimension(30, 30);
            }
        };
        JLabel titre = new JLabel(libelle);
        titre.setFont(Theme.police(Font.PLAIN, 12.5f));
        titre.putClientProperty("FlatLaf.style", "foreground: $Label.disabledForeground");
        JPanel haut = Ui.transparent(new BorderLayout(10, 0));
        haut.add(pastille, BorderLayout.WEST);
        haut.add(titre, BorderLayout.CENTER);

        detail.setFont(Theme.police(Font.PLAIN, 12f));
        JPanel bas = Ui.transparent(new BorderLayout(0, 2));
        bas.add(valeur, BorderLayout.NORTH);
        bas.add(detail, BorderLayout.SOUTH);

        add(haut, BorderLayout.NORTH);
        add(bas, BorderLayout.CENTER);
    }

    ValeurAnimee valeur() {
        return valeur;
    }

    void setValeur(double v) {
        valeur.setValeur(v);
        if (serie.isEmpty() || Math.abs(serie.peekLast() - v) > 1e-9) {
            serie.addLast(v);
            if (serie.size() > POINTS) {
                serie.removeFirst();
            }
        }
        repaint();
    }

    void setDetail(String texte, Color couleur) {
        detail.setText(texte);
        detail.setForeground(couleur != null ? couleur : Theme.texteDiscret());
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        if (avecCourbe && serie.size() > 1) {
            double[] pts = serie.stream().mapToDouble(Double::doubleValue).toArray();
            int l = Math.min(90, getWidth() / 3);
            Sparkline.dessiner((Graphics2D) g0, pts, getWidth() - l - 14, 14, l, 28, true);
        }
    }
}
