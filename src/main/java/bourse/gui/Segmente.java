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
    private final int[] pastilles;
    private int choix;
    private double position;
    private Timer animation;

    @SafeVarargs
    Segmente(String[] options, Supplier<Color>... couleurs) {
        this.options = options;
        this.couleurs = List.of(couleurs);
        this.pastilles = new int[options.length];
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

    /** Compteur affiché dans une pastille à côté du libellé de l'option {@code i} (0 : aucun). */
    void setPastille(int i, int nombre) {
        if (pastilles[i] != nombre) {
            pastilles[i] = Math.max(0, nombre);
            revalidate();
            repaint();
        }
    }

    private Font policePastille() {
        return Theme.police(Font.BOLD, 10.5f);
    }

    /** Largeur de la pastille de l'option {@code i}, espace compris (0 sans pastille). */
    private int largeurPastille(int i) {
        if (pastilles[i] <= 0) {
            return 0;
        }
        FontMetrics fm = getFontMetrics(policePastille());
        return 6 + Math.max(16, fm.stringWidth(texte(pastilles[i])) + 10);
    }

    private static String texte(int n) {
        return n > 99 ? "99+" : String.valueOf(n);
    }

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) {
            return super.getPreferredSize();
        }
        // Chaque option a la largeur du libellé le plus long, plus une marge confortable.
        FontMetrics fm = getFontMetrics(getFont());
        int plusLong = 0;
        for (int i = 0; i < options.length; i++) {
            plusLong = Math.max(plusLong, fm.stringWidth(options[i]) + largeurPastille(i));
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
            int lp = largeurPastille(i);
            int x = (int) (4 + i * largeur + (largeur - fm.stringWidth(options[i]) - lp) / 2);
            int base = (h + fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(options[i], x, base);
            if (lp > 0) {
                Font pf = policePastille();
                FontMetrics fp = g.getFontMetrics(pf);
                String n = texte(pastilles[i]);
                int pw = lp - 6;
                int ph = 16;
                int px0 = x + fm.stringWidth(options[i]) + 6;
                int py0 = (h - ph) / 2;
                g.setColor(Theme.baisse());
                g.fillRoundRect(px0, py0, pw, ph, ph, ph);
                g.setColor(Color.WHITE);
                g.setFont(pf);
                g.drawString(n, px0 + (pw - fp.stringWidth(n)) / 2, py0 + (ph + fp.getAscent() - fp.getDescent()) / 2);
                g.setFont(getFont());
            }
        }
        g.dispose();
    }
}
