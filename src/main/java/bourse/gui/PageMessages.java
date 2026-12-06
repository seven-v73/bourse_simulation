package bourse.gui;

import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Messagerie du client : alertes de la banque (découvert, liquidités inactives), virements
 * reçus, virements automatiques, règlements à terme, avis de gros porteurs... Les messages
 * non lus sont en gras ; « Tout marquer comme lu » remet le compteur à zéro.
 */
final class PageMessages extends JPanel {

    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final SessionClient session;
    private final DefaultListModel<MessageClient> modele = new DefaultListModel<>();
    private final JList<MessageClient> liste = new JList<>(modele);
    private final JButton toutLu = Ui.boutonSecondaire("Tout marquer comme lu", "valide");
    private final JLabel compteur = Ui.discret(" ", 12.5f);
    private final CardLayout cartes = new CardLayout();
    private final JPanel contenu = Ui.transparent(cartes);

    private final JLabel detailTitre = Ui.titre(" ", 15f);
    private final JLabel detailInfo = Ui.discret(" ", 12f);
    private final Badge detailNature = new Badge();
    private final JTextArea detailTexte = new JTextArea();
    private volatile boolean enCours;

    PageMessages(SessionClient session) {
        super(new BorderLayout(14, 0));
        setOpaque(false);
        this.session = session;

        liste.setCellRenderer(new Rendu());
        liste.setOpaque(false);
        liste.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        liste.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                afficherDetail(liste.getSelectedValue());
            }
        });
        JScrollPane defil = new JScrollPane(liste);
        defil.setBorder(BorderFactory.createEmptyBorder());
        defil.setOpaque(false);
        defil.getViewport().setOpaque(false);
        JLabel vide = Ui.paragraphe("Aucun message pour le moment. Les alertes de la banque, les virements reçus "
                + "et les avis de gros porteurs arriveront ici.", 12.5f);
        vide.setVerticalAlignment(JLabel.TOP);
        contenu.add(defil, "liste");
        contenu.add(vide, "vide");
        cartes.show(contenu, "vide");

        toutLu.setEnabled(false);
        toutLu.addActionListener(e -> marquerTout());
        JPanel droite = Ui.ligne(10, compteur, toutLu);
        Surface carteListe = new Surface(new BorderLayout(0, 10));
        carteListe.add(Surface.entete("Messagerie", "info", droite), BorderLayout.NORTH);
        carteListe.add(contenu, BorderLayout.CENTER);

        detailTexte.setEditable(false);
        detailTexte.setLineWrap(true);
        detailTexte.setWrapStyleWord(true);
        detailTexte.setOpaque(false);
        detailTexte.setFont(Theme.police(Font.PLAIN, 13f));
        detailTexte.setBorder(BorderFactory.createEmptyBorder());
        JScrollPane defilTexte = new JScrollPane(detailTexte);
        defilTexte.setBorder(BorderFactory.createEmptyBorder());
        defilTexte.setOpaque(false);
        defilTexte.getViewport().setOpaque(false);
        JPanel enteteDetail = Ui.transparent(new BorderLayout(0, 6));
        enteteDetail.add(Ui.ligne(0, detailNature), BorderLayout.NORTH);
        enteteDetail.add(detailTitre, BorderLayout.CENTER);
        enteteDetail.add(detailInfo, BorderLayout.SOUTH);
        Surface carteDetail = new Surface(new BorderLayout(0, 12));
        carteDetail.add(enteteDetail, BorderLayout.NORTH);
        carteDetail.add(defilTexte, BorderLayout.CENTER);
        carteDetail.setPreferredSize(new Dimension(320, 0));
        afficherDetail(null);

        add(carteListe, BorderLayout.CENTER);
        add(carteDetail, BorderLayout.EAST);
    }

    /** Recharge la messagerie depuis la banque. */
    void charger() {
        if (enCours) {
            return;
        }
        enCours = true;
        Ui.enFond(this, () -> {
            try {
                return session.banque().messages(session.jeton());
            } finally {
                enCours = false;
            }
        }, this::appliquer, session::echecDiscret);
    }

    private void appliquer(List<MessageClient> messages) {
        MessageClient choisi = liste.getSelectedValue();
        modele.clear();
        messages.forEach(modele::addElement);
        long nonLus = messages.stream().filter(m -> !m.lu()).count();
        compteur.setText(messages.isEmpty() ? " " : nonLus == 0 ? "tous lus (" + messages.size() + ")"
                : nonLus + " non lu(s) / " + messages.size());
        toutLu.setEnabled(nonLus > 0);
        cartes.show(contenu, messages.isEmpty() ? "vide" : "liste");
        if (choisi != null) {
            for (int i = 0; i < modele.size(); i++) {
                if (modele.get(i).id() == choisi.id()) {
                    liste.setSelectedIndex(i);
                    return;
                }
            }
        }
        if (!messages.isEmpty()) {
            liste.setSelectedIndex(0);
        } else {
            afficherDetail(null);
        }
    }

    private void marquerTout() {
        toutLu.setEnabled(false);
        Ui.enFond(this, () -> {
            session.banque().marquerMessagesLus(session.jeton());
            return null;
        }, r -> {
            charger();
            session.rafraichirCompte();
        }, ex -> {
            toutLu.setEnabled(true);
            session.echec(ex);
        });
    }

    private void afficherDetail(MessageClient m) {
        if (m == null) {
            detailNature.setVisible(false);
            detailTitre.setText("Aucun message sélectionné");
            detailInfo.setText(" ");
            detailTexte.setText("");
            return;
        }
        detailNature.setVisible(true);
        detailNature.set(m.nature().libelle(), couleur(m.nature()));
        detailTitre.setText("<html><div style='width:250px'>" + echapper(m.titre()) + "</div></html>");
        detailInfo.setText((m.dateSimulee() != null ? "Jour de bourse : " + m.dateSimulee() + "  ·  " : "")
                + (m.date() != null ? "reçu le " + HORODATAGE.format(m.date()) : ""));
        detailTexte.setText(m.texte());
        detailTexte.setCaretPosition(0);
    }

    private static String echapper(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static Color couleur(NatureMessage n) {
        return switch (n) {
            case ALERTE_DECOUVERT, CLOTURE -> Theme.baisse();
            case ALERTE_INACTIVITE, GROS_PORTEUR -> Theme.ambre();
            case VIREMENT_RECU -> Theme.hausse();
            case VIREMENT_AUTOMATIQUE -> new Color(0x06B6D4);
            case REGLEMENT_TERME -> new Color(0x8B5CF6);
            case ORDRE -> Theme.accent();
            default -> Theme.texteDiscret();
        };
    }

    /** Un message : pastille « non lu », titre, date simulée, nature et début du texte. */
    private static final class Rendu extends JComponent implements ListCellRenderer<MessageClient> {
        private MessageClient m;
        private boolean selection;

        @Override
        public Component getListCellRendererComponent(JList<? extends MessageClient> l, MessageClient valeur, int index,
                                                      boolean estSelectionne, boolean focus) {
            m = valeur;
            selection = estSelectionne;
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 60);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            int w = getWidth();
            int h = getHeight();
            if (selection) {
                g.setColor(Theme.alpha(Theme.accent(), Theme.sombre() ? 60 : 38));
                g.fillRoundRect(0, 2, w, h - 4, 12, 12);
            }
            g.setColor(Theme.grille());
            g.drawLine(8, h - 1, w - 8, h - 1);
            boolean nonLu = !m.lu();
            if (nonLu) {
                g.setColor(Theme.accent());
                g.fillOval(8, 15, 8, 8);
            }
            int x = 24;
            // Ligne 1 : titre (gras si non lu) et date simulée à droite.
            Font fDate = Theme.police(Font.PLAIN, 11.5f);
            FontMetrics fd = g.getFontMetrics(fDate);
            String date = m.dateSimulee() != null ? m.dateSimulee() : "";
            int ld = fd.stringWidth(date);
            Font fTitre = Theme.police(nonLu ? Font.BOLD : Font.PLAIN, 13.5f);
            g.setFont(fTitre);
            FontMetrics ft = g.getFontMetrics();
            g.setColor(Theme.texte());
            g.drawString(couper(m.titre(), ft, w - x - ld - 22), x, 23);
            g.setFont(fDate);
            g.setColor(Theme.texteDiscret());
            g.drawString(date, w - ld - 10, 23);
            // Ligne 2 : nature (pastille) et début du texte.
            Font fNature = Theme.police(Font.BOLD, 11f);
            FontMetrics fn = g.getFontMetrics(fNature);
            String nature = m.nature().libelle();
            int lp = fn.stringWidth(nature) + 16;
            Badge.peindre(g, nature, couleur(m.nature()), fNature, x, 32, lp, 20);
            Font fTexte = Theme.police(nonLu ? Font.BOLD : Font.PLAIN, 12f);
            g.setFont(fTexte);
            g.setColor(nonLu ? Theme.texte() : Theme.texteDiscret());
            String texte = m.texte() == null ? "" : m.texte().replace('\n', ' ');
            int xt = x + lp + 8;
            g.drawString(couper(texte, g.getFontMetrics(), w - xt - 10), xt, 46);
            g.dispose();
        }

        private static String couper(String s, FontMetrics fm, int max) {
            if (s == null) {
                return "";
            }
            if (max <= 0) {
                return "";
            }
            if (fm.stringWidth(s) <= max) {
                return s;
            }
            while (s.length() > 1 && fm.stringWidth(s + "…") > max) {
                s = s.substring(0, s.length() - 1);
            }
            return s + "…";
        }
    }
}
