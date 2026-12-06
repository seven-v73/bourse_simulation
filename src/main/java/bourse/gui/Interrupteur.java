package bourse.gui;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Interrupteur à bascule animé, avec un libellé à droite. */
final class Interrupteur extends JComponent {

    private final String libelle;
    private final List<Consumer<Boolean>> ecouteurs = new ArrayList<>();
    private boolean actif;
    private double position;
    private Timer animation;

    Interrupteur(String libelle) {
        this.libelle = libelle;
        setFont(Theme.police(Font.PLAIN, 13f));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (isEnabled()) {
                    setActif(!actif);
                    ecouteurs.forEach(c -> c.accept(actif));
                }
            }
        });
    }

    boolean estActif() {
        return actif;
    }

    void setActif(boolean valeur) {
        if (valeur == actif) {
            return;
        }
        actif = valeur;
        if (animation != null) {
            animation.stop();
        }
        double depart = position;
        animation = Anim.animer(220, t -> {
            position = Anim.lerp(depart, actif ? 1 : 0, t);
            repaint();
        }, null);
    }

    void surChangement(Consumer<Boolean> c) {
        ecouteurs.add(c);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(44 + 10 + fm.stringWidth(libelle), 26);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        int y = (getHeight() - 24) / 2;
        Color eteint = Theme.bordure();
        Color allume = Theme.accent();
        g.setColor(ValeurAnimee.melange(eteint, allume, position));
        g.fillRoundRect(0, y, 44, 24, 24, 24);
        int x = (int) Anim.lerp(3, 23, position);
        g.setColor(new Color(0, 0, 0, 50));
        g.fillOval(x, y + 4, 18, 18);
        g.setColor(Color.WHITE);
        g.fillOval(x, y + 3, 18, 18);
        g.setFont(getFont());
        g.setColor(Theme.texte());
        FontMetrics fm = g.getFontMetrics();
        g.drawString(libelle, 54, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
    }
}
