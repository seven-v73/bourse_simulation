package bourse.gui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Modèle de table générique : une ligne par objet, une fonction d'extraction par colonne.
 * Les colonnes « flash » clignotent en vert ou rouge quand leur valeur change.
 */
final class ModeleTable<T> extends AbstractTableModel {

    enum Format {
        TEXTE, CODE, DISCRET, ENTIER, EUROS, SIGNE_EUROS, POURCENT,
        /** Pourcentage dans une pastille colorée. */
        BADGE,
        /** Type de titre dans une pastille neutre. */
        ETIQUETTE,
        /** Valeur : double[] dessiné en mini-courbe. */
        SPARK
    }

    record Colonne<T>(String nom, Format format, boolean flash, Function<T, Object> valeur) {
    }

    private static final int DUREE_FLASH_MS = 900;

    private final Function<T, String> cle;
    private final List<Colonne<T>> colonnes;
    private List<T> lignes = List.of();
    /** Clé « ligne|colonne » -> {instant du changement, sens}. */
    private final Map<String, long[]> flashs = new HashMap<>();
    private JTable table;
    private Timer minuteurFlash;
    /** Teinte de fond propre à certaines lignes (null : aucune), sous la sélection et le survol. */
    private Function<T, Color> teinteLigne;

    @SafeVarargs
    ModeleTable(Function<T, String> cle, Colonne<T>... colonnes) {
        this.cle = cle;
        this.colonnes = List.of(colonnes);
    }

    static <T> Colonne<T> col(String nom, Format format, Function<T, Object> valeur) {
        return new Colonne<>(nom, format, false, valeur);
    }

    static <T> Colonne<T> flash(String nom, Format format, Function<T, Object> valeur) {
        return new Colonne<>(nom, format, true, valeur);
    }

    /** Remplace les lignes ; si leur nombre ne change pas, la sélection est conservée. */
    void setLignes(List<T> nouvelles) {
        if (cle != null) {
            Map<String, T> anciennes = new HashMap<>();
            lignes.forEach(l -> anciennes.put(cle.apply(l), l));
            long maintenant = System.currentTimeMillis();
            for (T n : nouvelles) {
                T a = anciennes.get(cle.apply(n));
                if (a == null) {
                    continue;
                }
                for (int c = 0; c < colonnes.size(); c++) {
                    Colonne<T> col = colonnes.get(c);
                    if (col.flash() && col.valeur().apply(a) instanceof Number va
                            && col.valeur().apply(n) instanceof Number vn) {
                        double d = vn.doubleValue() - va.doubleValue();
                        if (Math.abs(d) > 1e-9) {
                            flashs.put(cle.apply(n) + "|" + c, new long[]{maintenant, d > 0 ? 1 : -1});
                        }
                    }
                }
            }
            if (!flashs.isEmpty() && minuteurFlash != null) {
                minuteurFlash.start();
            }
        }
        boolean memeTaille = nouvelles.size() == lignes.size();
        lignes = List.copyOf(nouvelles);
        if (memeTaille && !lignes.isEmpty()) {
            fireTableRowsUpdated(0, lignes.size() - 1);
        } else {
            fireTableDataChanged();
        }
    }

    /** Intensité du clignotement (0 à 1) et sens, pour une cellule. */
    private double[] flash(int ligne, int colonne) {
        if (cle == null || ligne >= lignes.size()) {
            return null;
        }
        long[] f = flashs.get(cle.apply(lignes.get(ligne)) + "|" + colonne);
        if (f == null) {
            return null;
        }
        double age = (System.currentTimeMillis() - f[0]) / (double) DUREE_FLASH_MS;
        return age >= 1 ? null : new double[]{1 - Anim.easeOutCubic(age), f[1]};
    }

    /** Met certaines lignes en évidence par une teinte de fond (renvoyer null pour les autres). */
    void teinter(Function<T, Color> teinte) {
        this.teinteLigne = teinte;
    }

    private Color teinte(int ligneModele) {
        if (teinteLigne == null || ligneModele < 0 || ligneModele >= lignes.size()) {
            return null;
        }
        return teinteLigne.apply(lignes.get(ligneModele));
    }

    T ligne(int index) {
        return lignes.get(index);
    }

    List<T> lignes() {
        return lignes;
    }

    @Override
    public int getRowCount() {
        return lignes.size();
    }

    @Override
    public int getColumnCount() {
        return colonnes.size();
    }

    @Override
    public String getColumnName(int c) {
        return colonnes.get(c).nom();
    }

    @Override
    public Class<?> getColumnClass(int c) {
        return switch (colonnes.get(c).format()) {
            case TEXTE, CODE, DISCRET, ETIQUETTE -> String.class;
            case ENTIER -> Long.class;
            case SPARK -> Object.class;
            default -> Double.class;
        };
    }

    @Override
    public Object getValueAt(int l, int c) {
        return colonnes.get(c).valeur().apply(lignes.get(l));
    }

    /** Crée la table : rendus adaptés, survol de ligne, animation des clignotements. */
    JTable creerTable() {
        table = new JTable(this);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setShowVerticalLines(false);
        table.setFocusable(false);
        for (int c = 0; c < colonnes.size(); c++) {
            Format f = colonnes.get(c).format();
            table.getColumnModel().getColumn(c).setCellRenderer(f == Format.SPARK ? new RenduSpark() : new Rendu(f));
            int alignement = f == Format.TEXTE || f == Format.CODE || f == Format.DISCRET
                    ? SwingConstants.LEADING : SwingConstants.TRAILING;
            {
                DefaultTableCellRenderer entete = new DefaultTableCellRenderer() {
                    @Override
                    public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean fo, int l, int co) {
                        Component r = t.getTableHeader().getDefaultRenderer()
                                .getTableCellRendererComponent(t, v, s, fo, l, co);
                        if (r instanceof JLabel lab) {
                            lab.setHorizontalAlignment(alignement);
                        }
                        return r;
                    }
                };
                table.getColumnModel().getColumn(c).setHeaderRenderer(entete);
            }
        }
        MouseAdapter survol = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int l = table.rowAtPoint(e.getPoint());
                if (!Integer.valueOf(l).equals(table.getClientProperty("survol"))) {
                    table.putClientProperty("survol", l);
                    table.repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                table.putClientProperty("survol", -1);
                table.repaint();
            }
        };
        table.addMouseListener(survol);
        table.addMouseMotionListener(survol);
        minuteurFlash = new Timer(33, e -> {
            long maintenant = System.currentTimeMillis();
            flashs.values().removeIf(f -> maintenant - f[0] > DUREE_FLASH_MS);
            table.repaint();
            if (flashs.isEmpty()) {
                ((Timer) e.getSource()).stop();
            }
        });
        minuteurFlash.setCoalesce(true);
        return table;
    }

    /** Table dans un défilement sans bordure, prête à poser dans une carte. */
    JScrollPane creerDefilement() {
        JScrollPane sp = new JScrollPane(table != null ? table : creerTable());
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.putClientProperty("FlatLaf.style", "background: null");
        return sp;
    }

    private static Color fondLigne(JTable table, int ligne, boolean selection) {
        if (selection) {
            return Theme.alpha(Theme.accent(), Theme.sombre() ? 70 : 45);
        }
        Object s = table.getClientProperty("survol");
        if (s instanceof Integer i && i == ligne) {
            return Theme.alpha(Theme.texte(), Theme.sombre() ? 14 : 10);
        }
        return null;
    }

    /** Couleur d'une étiquette : type de titre, état d'un compte, statut d'une requête. */
    static Color couleurEtiquette(String etiquette) {
        return switch (etiquette) {
            case "Obligation", "Débiteur", "Refus", "Non enregistrée", "Suspendu" -> Theme.ambre();
            case "Matière première" -> new Color(0x8B5CF6);
            case "Fermable", "Erreur", "Session expirée" -> Theme.baisse();
            case "Ouvert", "OK", "Actif" -> Theme.hausse();
            case "Clos" -> Theme.texteDiscret();
            default -> Theme.accent();
        };
    }

    /** Formate les nombres, colore les variations, fait clignoter les changements. */
    private final class Rendu extends DefaultTableCellRenderer {
        private final Format format;
        private Color fondFlash;
        private Color fond;
        private String badge;
        private Color couleurBadge;

        Rendu(Format format) {
            this.format = format;
            setHorizontalAlignment(switch (format) {
                case TEXTE, CODE, DISCRET -> SwingConstants.LEFT;
                default -> SwingConstants.RIGHT;
            });
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object valeur, boolean selection,
                                                       boolean focus, int ligne, int colonne) {
            super.getTableCellRendererComponent(t, valeur, false, false, ligne, colonne);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
            setForeground(Theme.texte());
            setFont(t.getFont());
            badge = null;
            fond = fondLigne(t, ligne, selection);
            int modele = t.convertRowIndexToModel(ligne);
            if (fond == null) {
                fond = teinte(modele);
            }
            double[] f = flash(modele, t.convertColumnIndexToModel(colonne));
            fondFlash = f == null ? null : Theme.alpha(f[1] > 0 ? Theme.hausse() : Theme.baisse(),
                    (int) ((Theme.sombre() ? 55 : 40) * f[0]));
            switch (format) {
                case CODE -> setFont(Theme.police(Font.BOLD, 13f));
                case DISCRET -> setForeground(Theme.texteDiscret());
                case ETIQUETTE -> {
                    badge = String.valueOf(valeur);
                    couleurBadge = couleurEtiquette(badge);
                    setText("");
                }
                default -> { }
            }
            if (valeur instanceof Number n) {
                double v = n.doubleValue();
                switch (format) {
                    case ENTIER -> setText(String.format(Locale.FRANCE, "%,d", n.longValue()).replace(' ', ' ').replace(' ', ' '));
                    case EUROS -> {
                        setText(Ui.euros(v));
                        setFont(Theme.chiffres(13f));
                        if (f != null) {
                            setForeground(ValeurAnimee.melange(Theme.texte(), f[1] > 0 ? Theme.hausse() : Theme.baisse(), f[0]));
                        }
                    }
                    case SIGNE_EUROS -> {
                        setText((v > 0 ? "+" : "") + Ui.euros(v));
                        setForeground(Theme.couleur(v));
                    }
                    case POURCENT -> {
                        setText(Ui.pourcent(v));
                        setForeground(Theme.couleur(v));
                    }
                    case BADGE -> {
                        badge = (v >= 0 ? "▲ " : "▼ ") + Ui.pourcent(v);
                        couleurBadge = Theme.couleur(v);
                        setText("");
                    }
                    default -> { }
                }
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (fond != null) {
                g.setColor(fond);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            if (fondFlash != null) {
                g.setColor(fondFlash);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            if (badge != null) {
                Badge.peindre((Graphics2D) g, badge, couleurBadge, Theme.police(Font.BOLD, 12f), 4, 0, getWidth() - 14, getHeight());
            } else {
                super.paintComponent(g);
            }
        }
    }

    /** Mini-courbe dans une cellule. */
    private static final class RenduSpark extends JComponent implements TableCellRenderer {
        private double[] points;
        private Color fond;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object valeur, boolean selection,
                                                       boolean focus, int ligne, int colonne) {
            points = valeur instanceof double[] d ? d : null;
            fond = fondLigne(t, ligne, selection);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (fond != null) {
                g.setColor(fond);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            Sparkline.dessiner((Graphics2D) g, points, 10, 7, getWidth() - 20, getHeight() - 14, true);
        }
    }
}
