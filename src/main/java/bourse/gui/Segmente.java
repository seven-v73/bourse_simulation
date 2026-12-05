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
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Sélecteur segmenté : une pastille colorée glisse sous l'option choisie. */
final class Segmente extends JComponent {

    private final String[] options;
    private final List<Supplier<Color>> couleurs;
    private final List<IntConsumer> ecouteurs = new ArrayList<>();
    private int choix;
    private double position;
    private Timer animation;

    @SafeVarargs
    Segmente(String[] options, Supplier<Color>... couleurs) {
        this.options = options;
        this.couleurs = List.of(couleurs);
        setFont(Theme.police(Font.BOLD, 13.5f));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int i = Math.min(options.length - 1, Math.max(0, e.getX() * options.length / Math.max(1, getWidth())));
                setChoix(i);
            }
        });
    }

    int choix() {
        return choix;
    }

    void setChoix(int i) {
        if (i == choix) {
            return;
        }
        choix = i;
        if (animation != null) {
            animation.stop();
        }
        double depart = position;
        animation = Anim.animer(260, t -> {
            position = Anim.lerp(depart, choix, t);
            repaint();
        }, null);
        ecouteurs.forEach(c -> c.accept(choix));
    }

    void surChangement(IntConsumer c) {
        ecouteurs.add(c);
    }

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) {
            return super.getPreferredSize();
        }
        // Chaque option a la largeur du libellé le plus long, plus une marge confortable.
        FontMetrics fm = getFontMetrics(getFont());
        int plusLong = 0;
        for (String o : options) {
            plusLong = Math.max(plusLong, fm.stringWidth(o));
        }
        return new Dimension(Math.max(240, options.length * (plusLong + 32) + 8), 40);
    }

    /** Jamais écrasé en hauteur, même quand le conteneur manque de largeur. */
    @Override
    public Dimension getMinimumSize() {
        if (isMinimumSizeSet()) {
            return super.getMinimumSize();
        }
        return new Dimension(options.length * 48, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        int l = getWidth();
        int h = getHeight();
        g.setColor(Theme.alpha(Theme.texte(), Theme.sombre() ? 16 : 12));
        g.fillRoundRect(0, 0, l, h, 14, 14);
        double largeur = (double) (l - 8) / options.length;
        int bas = (int) Math.floor(position);
        int haut = Math.min(options.length - 1, bas + 1);
        Color c = ValeurAnimee.melange(couleurs.get(bas).get(), couleurs.get(haut).get(), position - bas);
        int px = (int) Math.round(4 + position * largeur);
        g.setColor(c);
        g.fillRoundRect(px, 4, (int) Math.round(largeur), h - 8, 11, 11);
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < options.length; i++) {
            double proximite = Math.max(0, 1 - Math.abs(position - i));
            g.setColor(ValeurAnimee.melange(Theme.texteDiscret(), Color.WHITE, proximite));
            int x = (int) (4 + i * largeur + (largeur - fm.stringWidth(options[i])) / 2);
            g.drawString(options[i], x, (h + fm.getAscent() - fm.getDescent()) / 2);
        }
        g.dispose();
    }
}
