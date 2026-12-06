package bourse.gui;

import bourse.client.Affichage;
import bourse.commun.BourseException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.Timer;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.rmi.ConnectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Utilitaires partagés par les fenêtres : formats, boutons, appels distants en arrière-plan. */
final class Ui {

    private Ui() {
    }

    static String euros(double montant) {
        return Affichage.euros(montant);
    }

    static String eurosCompact(double montant) {
        double a = Math.abs(montant);
        if (a >= 1e6) {
            return String.format(Locale.FRANCE, "%.2f M€", montant / 1e6);
        }
        if (a >= 1e4) {
            return String.format(Locale.FRANCE, "%.1f k€", montant / 1e3);
        }
        return euros(montant);
    }

    static String pourcent(double p) {
        return String.format(Locale.FRANCE, "%+.2f %%", p);
    }

    static String entier(long n) {
        return String.format(Locale.FRANCE, "%,d", n).replace(' ', ' ').replace(' ', ' ');
    }

    // ------------------------------------------------------------------ appels distants

    /** Action distante, susceptible d'échouer. */
    interface Tache<T> {
        T executer() throws Exception;
    }

    /**
     * Exécute un appel RMI hors du fil graphique, puis passe le résultat à {@code succes}
     * sur le fil graphique. Une erreur s'affiche en notification.
     */
    static <T> void enFond(Component parent, Tache<T> tache, Consumer<T> succes) {
        enFond(parent, tache, succes, null);
    }

    static <T> void enFond(Component parent, Tache<T> tache, Consumer<T> succes, Consumer<Throwable> echec) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return tache.executer();
            }

            @Override
            protected void done() {
                try {
                    succes.accept(get());
                } catch (ExecutionException e) {
                    if (echec != null) {
                        echec.accept(e.getCause());
                    } else {
                        erreur(parent, e.getCause());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    static void erreur(Component parent, Throwable t) {
        String titre = t instanceof BourseException ? "Opération refusée" : "Problème de connexion";
        Toast.erreur(parent, titre, message(t));
    }

    static String message(Throwable t) {
        if (t instanceof BourseException) {
            return t.getMessage();
        }
        if (t instanceof ConnectException) {
            return "Serveur injoignable. Le serveur est-il démarré ?";
        }
        if (t instanceof NotBoundException) {
            return "Service introuvable sur ce serveur : " + t.getMessage();
        }
        if (t instanceof RemoteException) {
            Throwable cause = t.getCause();
            return "Erreur de communication" + (cause != null ? " : " + cause.getMessage() : "");
        }
        return t.toString();
    }

    // ------------------------------------------------------------------ composants

    /** Bouton plein, coloré (action principale). */
    static JButton boutonPrincipal(String texte, String icone, Color couleur) {
        JButton b = new JButton(texte);
        if (icone != null) {
            b.setIcon(Theme.icone(icone, 16, Color.WHITE));
            b.setIconTextGap(8);
        }
        String hex = hex(couleur);
        String survol = hex(couleur.brighter());
        String presse = hex(couleur.darker());
        b.putClientProperty("FlatLaf.style", "arc: 12; borderWidth: 0; focusWidth: 0; innerFocusWidth: 0;"
                + "background: " + hex + "; foreground: #FFFFFF; hoverBackground: " + survol
                + "; pressedBackground: " + presse + "; margin: 9,18,9,18; font: bold");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Bouton discret, avec icône. */
    static JButton boutonSecondaire(String texte, String icone) {
        JButton b = new JButton(texte);
        if (icone != null) {
            b.setIcon(Theme.icone(icone, 16));
            b.setIconTextGap(8);
        }
        b.putClientProperty("FlatLaf.style", "arc: 12; margin: 8,14,8,14");
        b.setHorizontalAlignment(JButton.LEFT);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Bouton-icône sans fond (barre d'outils). */
    static JButton boutonIcone(String icone, String infobulle) {
        JButton b = new JButton(Theme.icone(icone, 18));
        b.setToolTipText(infobulle);
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        b.putClientProperty("FlatLaf.style", "arc: 10; margin: 6,6,6,6");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setFocusable(false);
        return b;
    }

    /** Bouton de bascule clair / sombre, dont l'icône suit le thème. */
    static JButton boutonTheme() {
        JButton b = boutonIcone(Theme.sombre() ? "soleil" : "lune", "Thème clair / sombre");
        b.addActionListener(e -> Theme.basculer());
        Theme.surChangement(() -> b.setIcon(Theme.icone(Theme.sombre() ? "soleil" : "lune", 18)));
        return b;
    }

    /** Petite puce cliquable (raccourcis de quantité, comptes de démo...). */
    static JButton puce(String texte) {
        JButton b = new JButton(texte);
        b.putClientProperty("FlatLaf.style", "arc: 999; margin: 3,10,3,10; font: -1");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setFocusable(false);
        return b;
    }

    static JLabel titre(String texte, float taille) {
        JLabel l = new JLabel(texte);
        l.setFont(Theme.police(Font.BOLD, taille));
        return l;
    }

    static JLabel discret(String texte, float taille) {
        JLabel l = new JLabel(texte);
        l.setFont(Theme.police(Font.PLAIN, taille));
        l.putClientProperty("FlatLaf.style", "foreground: $Label.disabledForeground");
        return l;
    }

    static JPanel ligne(int espace, Component... composants) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, espace, 0));
        p.setOpaque(false);
        for (Component c : composants) {
            p.add(c);
        }
        return p;
    }

    /** Champ numérique sans séparateur de milliers à l'anglaise (« 1,099 »). */
    static JSpinner spinner(int valeur, int min, int max, int pas) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(valeur, min, max, pas));
        s.setEditor(new JSpinner.NumberEditor(s, "#"));
        return s;
    }

    /** Largeurs préférées des colonnes d'une table, dans l'ordre. */
    static void largeurs(JTable table, int... px) {
        for (int i = 0; i < px.length && i < table.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(px[i]);
        }
    }

    static <C extends JComponent> C marge(C c, int haut, int gauche, int bas, int droite) {
        c.setBorder(BorderFactory.createEmptyBorder(haut, gauche, bas, droite));
        return c;
    }

    static JPanel transparent(java.awt.LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    /**
     * Texte discret sur plusieurs lignes, qui se replie à la largeur que lui donne sa mise en
     * page (sa largeur préférée est minime : il ne force jamais l'élargissement du conteneur).
     */
    static JLabel paragraphe(String texte, float taille) {
        JLabel l = new Paragraphe();
        l.setFont(Theme.police(Font.PLAIN, taille));
        l.putClientProperty("FlatLaf.style", "foreground: $Label.disabledForeground");
        l.setText(texte);
        return l;
    }

    /** Libellé HTML replié à sa largeur courante (voir {@link #paragraphe}). */
    static final class Paragraphe extends JLabel {
        private int derniereLargeur = -1;

        @Override
        public void setText(String texte) {
            String t = texte == null ? "" : texte;
            super.setText(t.startsWith("<html>") ? t : "<html>" + t.replace("&", "&amp;").replace("<", "&lt;") + "</html>");
            derniereLargeur = -1;
        }

        @Override
        public Dimension getPreferredSize() {
            if (isPreferredSizeSet()) {
                return super.getPreferredSize();
            }
            Object v = getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            java.awt.Insets i = getInsets();
            int largeur = (getWidth() > 0 ? getWidth() : 320) - i.left - i.right;
            if (!(v instanceof javax.swing.text.View vue) || largeur <= 0) {
                return super.getPreferredSize();
            }
            vue.setSize(largeur, 0);
            int h = (int) Math.ceil(vue.getPreferredSpan(javax.swing.text.View.Y_AXIS));
            return new Dimension(40, h + i.top + i.bottom);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(40, getPreferredSize().height);
        }

        @Override
        public void setBounds(int x, int y, int largeur, int hauteur) {
            super.setBounds(x, y, largeur, hauteur);
            if (largeur != derniereLargeur) {
                derniereLargeur = largeur;
                javax.swing.SwingUtilities.invokeLater(this::revalidate);
            }
        }
    }

    /** Montant saisi (« 1 250,50 € » accepté) ; NaN s'il est vide ou invalide. */
    static double montant(String saisie) {
        if (saisie == null || saisie.isBlank()) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(saisie.replace(" ", "").replace("\u00a0", "").replace("\u202f", "")
                    .replace("€", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Montant au format de saisie (« 1250,50 »), sans séparateur de milliers. */
    static String saisieMontant(double montant) {
        return String.format(Locale.FRANCE, "%.2f", montant).replace(",00", "");
    }

    /** Champ de saisie au style de l'application : texte indicatif et icône à gauche. */
    static JTextField champ(String indication, String icone) {
        JTextField t = new JTextField();
        if (indication != null) {
            t.putClientProperty("JTextField.placeholderText", indication);
        }
        if (icone != null) {
            t.putClientProperty("JTextField.leadingIcon", Theme.icone(icone, 16));
        }
        t.putClientProperty("FlatLaf.style", "margin: 6,8,6,8");
        return t;
    }

    /**
     * Action irréversible en deux clics, sans fenêtre : le premier clic transforme le bouton
     * en demande de confirmation ({@code demande}) pendant quelques secondes, le second
     * exécute {@code action}.
     */
    static void aConfirmer(JButton bouton, String demande, Runnable action) {
        Timer[] delai = new Timer[1];
        String[] libelle = new String[1];
        Runnable desarmer = () -> {
            if (delai[0] != null) {
                delai[0].stop();
                delai[0] = null;
                bouton.setText(libelle[0]);
            }
        };
        bouton.addActionListener(e -> {
            if (delai[0] == null) {
                libelle[0] = bouton.getText();
                bouton.setText(demande);
                delai[0] = new Timer(4000, x -> desarmer.run());
                delai[0].setRepeats(false);
                delai[0].start();
            } else {
                desarmer.run();
                action.run();
            }
        });
    }

    /** Défilement vertical d'un contenu qui suit la largeur disponible (formulaires, listes de cartes). */
    static JScrollPane defilementVertical(JComponent contenu) {
        JPanel suivi = new SuiviLargeur();
        suivi.add(contenu, java.awt.BorderLayout.CENTER);
        JScrollPane sp = new JScrollPane(suivi);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    /** Panneau qui prend la largeur de la vue et sa hauteur préférée (ou celle de la vue si plus grande). */
    private static final class SuiviLargeur extends JPanel implements Scrollable {
        SuiviLargeur() {
            super(new java.awt.BorderLayout());
            setOpaque(false);
        }

        @Override
        public java.awt.Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return Math.max(16, r.height - 32);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }
}
