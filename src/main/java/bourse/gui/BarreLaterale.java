package bourse.gui;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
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
import java.util.function.Supplier;

/** Barre de navigation latérale : logo, entrées de menu avec indicateur animé, actions en pied. */
final class BarreLaterale extends JPanel {

    private final JPanel menu = new JPanel();
    private final JPanel pied = new JPanel();
    private final List<Entree> entrees = new ArrayList<>();
    private final Consumer<String> navigation;

    BarreLaterale(JComponent entete, Consumer<String> navigation) {
        super(new BorderLayout());
        this.navigation = navigation;
        setPreferredSize(new Dimension(224, 0));
        setBorder(javax.swing.BorderFactory.createEmptyBorder(18, 14, 14, 14));
        menu.setLayout(new BoxLayout(menu, BoxLayout.Y_AXIS));
        menu.setOpaque(false);
        pied.setLayout(new BoxLayout(pied, BoxLayout.Y_AXIS));
        pied.setOpaque(false);
        JPanel haut = new JPanel(new BorderLayout(0, 22));
        haut.setOpaque(false);
        haut.add(entete, BorderLayout.NORTH);
        haut.add(menu, BorderLayout.CENTER);
        add(haut, BorderLayout.NORTH);
        add(pied, BorderLayout.SOUTH);
    }

    void ajouter(String nom, String libelle, String icone) {
        Entree e = new Entree(nom, libelle, icone);
        entrees.add(e);
        menu.add(e);
        menu.add(Box.createVerticalStrut(4));
        if (entrees.size() == 1) {
            e.setSelection(true);
        }
    }

    void ajouterPied(JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        pied.add(c);
        pied.add(Box.createVerticalStrut(6));
    }

    void selectionner(String nom) {
        marquer(nom);
        navigation.accept(nom);
    }

    /** Met l'entrée en évidence sans déclencher la navigation (retour arrière, lien interne). */
    void marquer(String nom) {
        for (Entree e : entrees) {
            if (e.selection != e.nom.equals(nom)) {
                e.setSelection(e.nom.equals(nom));
            }
        }
    }

    /** Pastille d'activité à droite d'une entrée (session ouverte...) ; null pour l'enlever. */
    void indiquer(String nom, Supplier<Color> couleur) {
        for (Entree e : entrees) {
            if (e.nom.equals(nom)) {
                e.indicateur = couleur;
                e.repaint();
            }
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(Theme.laterale());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Theme.bordure());
        g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
    }

    /** Une entrée de menu : icône + libellé, fond animé au survol et à la sélection. */
    private final class Entree extends JComponent {
        private final String nom;
        private final String libelle;
        private final String icone;
        private boolean selection;
        private Supplier<Color> indicateur;
        private double survol;
        private double actif;
        private Timer animation;

        Entree(String nom, String libelle, String icone) {
            this.nom = nom;
            this.libelle = libelle;
            this.icone = icone;
            setFont(Theme.police(Font.BOLD, 13.5f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setAlignmentX(LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    animer(1, actif);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    animer(0, actif);
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    selectionner(nom);
                }
            });
        }

        void setSelection(boolean s) {
            selection = s;
            animer(survol, s ? 1 : 0);
        }

        private void animer(double cibleSurvol, double cibleActif) {
            if (animation != null) {
                animation.stop();
            }
            double s0 = survol;
            double a0 = actif;
            animation = Anim.animer(200, t -> {
                survol = Anim.lerp(s0, cibleSurvol, t);
                actif = Anim.lerp(a0, cibleActif, t);
                repaint();
            }, null);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 40);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            int alphaSurvol = (int) (survol * (Theme.sombre() ? 14 : 10));
            g.setColor(Theme.alpha(Theme.texte(), alphaSurvol));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            if (actif > 0) {
                g.setColor(Theme.alpha(Theme.accent(), (int) (actif * (Theme.sombre() ? 60 : 38))));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g.setColor(Theme.accent());
                int h = (int) (actif * 20);
                g.fillRoundRect(0, (getHeight() - h) / 2, 3, h, 3, 3);
            }
            Color c = ValeurAnimee.melange(Theme.texteDiscret(), Theme.texte(), Math.max(actif, survol));
            Theme.icone(icone, 18, actif > 0.5 ? Theme.accent() : c).paintIcon(this, g, 14, (getHeight() - 18) / 2);
            g.setFont(getFont());
            g.setColor(c);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(libelle, 44, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            if (indicateur != null) {
                Color i = indicateur.get();
                g.setColor(Theme.alpha(i, 60));
                g.fillOval(getWidth() - 22, getHeight() / 2 - 6, 12, 12);
                g.setColor(i);
                g.fillOval(getWidth() - 19, getHeight() / 2 - 3, 6, 6);
            }
            g.dispose();
        }
    }

    /** En-tête standard : logo de l'application. */
    static JComponent logo(String nom, String sousTitre) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        JComponent icone = Marque.composant(28);
        p.add(icone, BorderLayout.WEST);
        JPanel textes = new JPanel(new BorderLayout());
        textes.setOpaque(false);
        textes.add(Ui.titre(nom, 15f), BorderLayout.NORTH);
        textes.add(Ui.discret(sousTitre, 11.5f), BorderLayout.SOUTH);
        p.add(textes, BorderLayout.CENTER);
        return p;
    }
}
