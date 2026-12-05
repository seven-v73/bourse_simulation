package bourse.gui;

import bourse.client.Affichage;
import bourse.commun.BourseException;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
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

    static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }
}
