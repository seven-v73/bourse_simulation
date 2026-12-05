package bourse.gui;

import bourse.commun.InfoTitre;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/**
 * Tuile d'un titre pour la vue « carte du marché » : cours animé, variation,
 * mini-courbe ; le fond se teinte selon l'ampleur de la variation.
 */
final class TuileTitre extends Surface {

    private final String code;
    private final HistoriqueCours historique;
    private final JLabel libelle = new JLabel(" ");
    private final ValeurAnimee cours = new ValeurAnimee(Ui::euros, 19f);
    private final Badge variation = new Badge();
    private double var;
    private boolean selectionnee;

    TuileTitre(String code, HistoriqueCours historique, Consumer<String> clic) {
        super(new BorderLayout(0, 4));
        this.code = code;
        this.historique = historique;
        interactive();
        setPreferredSize(new Dimension(200, 132));

        JLabel titre = new JLabel(code);
        titre.setFont(Theme.police(Font.BOLD, 15f));
        libelle.setFont(Theme.police(Font.PLAIN, 11.5f));
        libelle.putClientProperty("FlatLaf.style", "foreground: $Label.disabledForeground");
        JPanel haut = new JPanel(new BorderLayout());
        haut.setOpaque(false);
        JPanel noms = new JPanel(new BorderLayout());
        noms.setOpaque(false);
        noms.add(titre, BorderLayout.NORTH);
        noms.add(libelle, BorderLayout.SOUTH);
        haut.add(noms, BorderLayout.CENTER);
        haut.add(variation, BorderLayout.EAST);
        add(haut, BorderLayout.NORTH);
        JPanel milieu = new JPanel(new BorderLayout());
        milieu.setOpaque(false);
        milieu.add(cours, BorderLayout.NORTH);
        add(milieu, BorderLayout.CENTER);

        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                clic.accept(code);
            }
        };
        addMouseListener(m);
    }

    void mettreAJour(InfoTitre t) {
        libelle.setText(t.libelle());
        cours.setValeur(t.cours());
        var = t.variation();
        variation.set((var >= 0 ? "▲ " : "▼ ") + Ui.pourcent(var), Theme.couleur(var));
        repaint();
    }

    void setSelectionnee(boolean s) {
        selectionnee = s;
        repaint();
    }

    String code() {
        return code;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Teinte « carte de chaleur » : jusqu'à ±5 % de variation.
        int intensite = (int) Math.min(55, Math.abs(var) / 5 * 55);
        g.setColor(Theme.alpha(Theme.couleur(var), intensite));
        g.fillRoundRect(0, 1, getWidth() - 1, getHeight() - 4, ARC, ARC);
        if (selectionnee) {
            g.setColor(Theme.accent());
            g.setStroke(new java.awt.BasicStroke(2f));
            g.drawRoundRect(1, 2, getWidth() - 3, getHeight() - 6, ARC, ARC);
        }
        Sparkline.dessiner(g, historique.derniers(code, 80), 16, getHeight() - 44, getWidth() - 32, 30, true);
        g.dispose();
    }
}
