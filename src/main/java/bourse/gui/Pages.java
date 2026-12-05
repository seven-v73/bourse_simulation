package bourse.gui;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.AlphaComposite;
import java.awt.CardLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** Conteneur de pages avec fondu enchaîné et léger glissement à chaque changement. */
final class Pages extends JPanel {

    private final CardLayout cartes = new CardLayout();
    private BufferedImage ancienne;
    private double transition = 1;

    Pages() {
        setLayout(cartes);
        setOpaque(false);
    }

    void ajouter(String nom, JComponent page) {
        add(page, nom);
    }

    void afficher(String nom) {
        if (getWidth() > 0 && getHeight() > 0) {
            ancienne = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = ancienne.createGraphics();
            paint(g);
            g.dispose();
        }
        cartes.show(this, nom);
        transition = 0;
        Anim.animer(280, t -> {
            transition = t;
            repaint();
        }, () -> ancienne = null);
    }

    @Override
    protected void paintChildren(Graphics g0) {
        if (transition >= 1 || ancienne == null) {
            super.paintChildren(g0);
            return;
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setComposite(AlphaComposite.SrcOver.derive((float) (1 - transition)));
        g.drawImage(ancienne, 0, 0, null);
        g.setComposite(AlphaComposite.SrcOver.derive((float) transition));
        g.translate(0, (int) ((1 - transition) * 14));
        super.paintChildren(g);
        g.dispose();
    }
}
