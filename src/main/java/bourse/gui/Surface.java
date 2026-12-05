package bourse.gui;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Carte à coins arrondis, fond détaché du fond de fenêtre. Peut réagir au survol
 * (fond éclairci progressivement) et porter un en-tête icône + titre.
 */
class Surface extends JPanel {

    static final int ARC = 18;

    private double survol;
    private Timer animation;
    private boolean interactive;

    Surface(LayoutManager layout) {
        super(layout);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
    }

    Surface() {
        this(new BorderLayout());
    }

    /** Carte avec un en-tête (icône + titre) et un contenu. */
    static Surface avecTitre(String titre, String icone, JComponent contenu) {
        Surface s = new Surface(new BorderLayout(0, 10));
        s.add(entete(titre, icone, null), BorderLayout.NORTH);
        s.add(contenu, BorderLayout.CENTER);
        return s;
    }

    static JPanel entete(String titre, String icone, JComponent droite) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        JLabel l = new JLabel(titre);
        l.setFont(Theme.police(Font.BOLD, 14f));
        if (icone != null) {
            Icon i = Theme.icone(icone, 16);
            l.setIcon(i);
            l.setIconTextGap(8);
        }
        p.add(l, BorderLayout.WEST);
        if (droite != null) {
            p.add(droite, BorderLayout.EAST);
        }
        return p;
    }

    /** Active l'effet de survol et le curseur « main ». */
    Surface interactive() {
        interactive = true;
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                animerSurvol(1);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (!contains(e.getPoint())) {
                    animerSurvol(0);
                }
            }
        };
        addMouseListener(m);
        return this;
    }

    private void animerSurvol(double cible) {
        if (animation != null) {
            animation.stop();
        }
        double depart = survol;
        animation = Anim.animer(180, t -> {
            survol = Anim.lerp(depart, cible, t);
            repaint();
        }, null);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color fond = Theme.surface();
        if (survol > 0) {
            Color s = Theme.surfaceSurvol();
            fond = new Color(
                    (int) Anim.lerp(fond.getRed(), s.getRed(), survol),
                    (int) Anim.lerp(fond.getGreen(), s.getGreen(), survol),
                    (int) Anim.lerp(fond.getBlue(), s.getBlue(), survol));
        }
        // Ombre douce sous la carte (plus marquée au survol).
        if (interactive) {
            g.setColor(new Color(0, 0, 0, (int) (Theme.sombre() ? 40 + 50 * survol : 12 + 25 * survol)));
            g.fillRoundRect(1, 4, getWidth() - 2, getHeight() - 4, ARC, ARC);
        }
        g.setColor(fond);
        g.fillRoundRect(0, 1, getWidth() - 1, getHeight() - 4, ARC, ARC);
        Color bord = Theme.bordure();
        if (survol > 0) {
            bord = Theme.alpha(Theme.accent(), (int) (60 + 120 * survol));
        }
        g.setColor(bord);
        g.drawRoundRect(0, 1, getWidth() - 1, getHeight() - 4, ARC, ARC);
        g.dispose();
    }
}
