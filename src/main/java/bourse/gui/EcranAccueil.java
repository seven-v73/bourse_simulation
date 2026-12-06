package bourse.gui;

import bourse.commun.BourseService;
import bourse.reseau.Decouverte;
import bourse.reseau.Reseau;
import bourse.serveur.ServeurBourse;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.rmi.server.ExportException;
import java.util.function.Supplier;

/**
 * Écran d'accueil : serveur (démarrage, recherche sur le réseau), accès aux trois espaces,
 * QR code de l'interface web et journal du serveur.
 */
final class EcranAccueil extends Ecran {

    private final JTextField hote = new JTextField(Reseau.adresseLocale(), 11);
    private final JButton rechercher = Ui.boutonSecondaire("Rechercher", "reseau");
    private final CarteQr carteQr = new CarteQr();
    private final JSpinner port = Ui.spinner(1099, 1, 65535, 1);
    private final JSpinner periode = Ui.spinner(2000, 100, 60_000, 100);
    private final JButton demarrer = Ui.boutonPrincipal("Démarrer le serveur", "jouer", Theme.accent());
    private final PastilleStatut etat = new PastilleStatut();
    private final JLabel adresse = Ui.discret(" ", 11.5f);
    /** Mot de passe administrateur du serveur démarré sur ce poste (vide sinon). */
    private final JLabel motDePasseAdmin = Ui.discret(" ", 11.5f);
    private final JTextPane journal = new JTextPane();
    private final Timer suivi = new Timer(2000, e -> suivreMarche());
    private volatile boolean suiviEnCours;
    private BourseService bourse;

    EcranAccueil() {
        rediriger();
        entete("Accueil", Marque.SLOGAN + "  ·  postes Java, navigateurs et mobiles du réseau local, en temps réel");
        etat.setEtat("Arrêté", Theme::texteDiscret, false);

        // Serveur.
        Surface serveur = new Surface(new BorderLayout(20, 0));
        serveur.add(Surface.entete("Serveur", "serveur", null), BorderLayout.WEST);
        JPanel champs = Ui.ligne(10,
                Ui.discret("Adresse", 12.5f), hote, rechercher,
                Ui.discret("Port", 12.5f), port,
                Ui.discret("Cotation (ms)", 12.5f), periode);
        hote.putClientProperty("FlatLaf.style", "margin: 5,8,5,8");
        port.setPreferredSize(new Dimension(84, port.getPreferredSize().height + 6));
        periode.setPreferredSize(new Dimension(84, periode.getPreferredSize().height + 6));
        serveur.add(champs, BorderLayout.CENTER);
        serveur.add(demarrer, BorderLayout.EAST);
        demarrer.addActionListener(e -> demarrerServeur());
        rechercher.setToolTipText("Chercher les serveurs Cotalis sur le réseau local");
        rechercher.addActionListener(e -> rechercherServeurs());

        // Les trois espaces : ils s'ouvrent dans cette même fenêtre.
        JPanel cartes = Ui.transparent(new GridLayout(1, 4, 16, 0));
        cartes.add(carteAction("Client bancaire", "Portefeuilles, ordres et suivi de votre compte en temps réel",
                "banque", Theme::accent, "client"));
        cartes.add(carteAction("Gros porteur", "Ordres massifs et stratégie automatique qui font bouger les cours",
                "eclair", Theme::ambre, "porteur"));
        cartes.add(carteAction("Salle de marché", "Carte des titres et courbes en direct",
                "graphique", Theme::hausse, "marche"));
        cartes.add(carteQr);
        cartes.setPreferredSize(new Dimension(0, 222));

        // Journal du serveur.
        journal.setEditable(false);
        journal.setOpaque(false);
        journal.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane defil = new JScrollPane(journal);
        defil.setBorder(BorderFactory.createEmptyBorder());
        defil.setOpaque(false);
        defil.getViewport().setOpaque(false);
        Surface carteJournal = Surface.avecTitre("Journal du serveur", "historique", defil);

        JPanel haut = Ui.transparent(new BorderLayout(0, 18));
        haut.add(serveur, BorderLayout.NORTH);
        haut.add(cartes, BorderLayout.CENTER);

        JPanel contenu = Ui.transparent(new BorderLayout(0, 18));
        contenu.add(haut, BorderLayout.NORTH);
        contenu.add(carteJournal, BorderLayout.CENTER);
        add(contenu, BorderLayout.CENTER);
        suivi.start();
    }

    /** Résumé du serveur, affiché en pied de la barre latérale sur tous les écrans. */
    JComponent resumeServeur() {
        JPanel p = Ui.transparent(new BorderLayout(0, 2));
        p.add(Ui.discret("SERVEUR", 10.5f), BorderLayout.NORTH);
        p.add(Ui.ligne(0, etat), BorderLayout.CENTER);
        adresse.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
        motDePasseAdmin.setBorder(BorderFactory.createEmptyBorder(1, 4, 8, 0));
        motDePasseAdmin.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        motDePasseAdmin.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                app.aller(ServeurBourse.motDePasseAdmin() != null ? "admin" : "accueil");
            }
        });
        JPanel bas = Ui.transparent(new BorderLayout(0, 0));
        bas.add(adresse, BorderLayout.NORTH);
        bas.add(motDePasseAdmin, BorderLayout.SOUTH);
        p.add(bas, BorderLayout.SOUTH);
        p.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        p.setToolTipText("Ouvrir l'accueil (serveur et journal)");
        p.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                app.aller("accueil");
            }
        });
        return p;
    }

    /** Grande carte cliquable donnant accès à un espace. */
    private JComponent carteAction(String titre, String description, String icone, Supplier<Color> teinte, String ecran) {
        Surface s = new Surface(new BorderLayout(0, 12)).interactive();
        s.setBorder(BorderFactory.createEmptyBorder(20, 20, 18, 20));
        JComponent pastille = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.alpha(teinte.get(), Theme.sombre() ? 45 : 30));
                g.fillRoundRect(0, 0, 48, 48, 14, 14);
                Theme.icone(icone, 24, teinte.get()).paintIcon(this, g, 12, 12);
                g.dispose();
            }
        };
        pastille.setPreferredSize(new Dimension(48, 48));
        JPanel hautCarte = Ui.transparent(new BorderLayout());
        hautCarte.add(pastille, BorderLayout.WEST);
        s.add(hautCarte, BorderLayout.NORTH);
        JPanel textes = Ui.transparent(new BorderLayout(0, 6));
        textes.add(Ui.titre(titre, 17f), BorderLayout.NORTH);
        textes.add(Ui.discret("<html>" + description + "</html>", 12.5f), BorderLayout.CENTER);
        s.add(textes, BorderLayout.CENTER);
        JLabel ouvrir = new JLabel("Ouvrir  →");
        ouvrir.setFont(Theme.police(Font.BOLD, 13f));
        ouvrir.setForeground(teinte.get());
        Theme.surChangement(() -> ouvrir.setForeground(teinte.get()));
        s.add(ouvrir, BorderLayout.SOUTH);
        s.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                app.aller(ecran);
            }
        });
        return s;
    }

    String hote() {
        return hote.getText().trim();
    }

    int port() {
        return (Integer) port.getValue();
    }

    /** Lancement avec {@code --distant hôte port}. */
    void distant(String h, int p) {
        hote.setText(h);
        port.setValue(p);
        enLigne("Distant", Theme::accent, false, h + ":" + p);
        suivreMarche();
    }

    private void enLigne(String texte, Supplier<Color> couleur, boolean pulse, String detail) {
        etat.setEtat(texte, couleur, pulse);
        adresse.setText(detail == null ? " " : detail);
    }

    /**
     * Sans argument : rejoint le serveur trouvé sur le réseau s'il tourne sur une autre
     * machine, sinon démarre un serveur ici.
     */
    void demarrageAutomatique() {
        enLigne("Recherche…", Theme::texteDiscret, true, "sur le réseau local");
        Ui.enFond(this, () -> Decouverte.chercher(1200), trouves -> {
            Decouverte.Serveur distant = trouves.stream()
                    .filter(s -> !Reseau.estLocale(s.hote()))
                    .findFirst().orElse(null);
            if (distant != null) {
                rejoindre(distant);
            } else {
                demarrerServeur();
            }
        }, ex -> demarrerServeur());
    }

    private void rechercherServeurs() {
        rechercher.setEnabled(false);
        Ui.enFond(this, () -> Decouverte.chercher(1500), trouves -> {
            rechercher.setEnabled(true);
            if (trouves.isEmpty()) {
                Toast.info(this, "Aucun serveur trouvé",
                        "Vérifiez que les appareils sont sur le même réseau (et le pare-feu), ou saisissez l'adresse.");
            } else if (trouves.size() == 1) {
                rejoindre(trouves.get(0));
            } else {
                JPopupMenu menu = new JPopupMenu();
                for (Decouverte.Serveur s : trouves) {
                    JMenuItem item = new JMenuItem(s.machine() + "  —  " + s.hote() + ":" + s.portRmi());
                    item.addActionListener(e -> rejoindre(s));
                    menu.add(item);
                }
                menu.show(rechercher, 0, rechercher.getHeight() + 4);
            }
        }, ex -> rechercher.setEnabled(true));
    }

    private void rejoindre(Decouverte.Serveur s) {
        hote.setText(s.hote());
        port.setValue(s.portRmi());
        bourse = null;
        carteQr.definir(s.portWeb() > 0 ? s.adresseWeb() : null);
        boolean ici = Reseau.estLocale(s.hote());
        enLigne(ici ? "Local" : "Connecté", ici ? Theme::hausse : Theme::accent, true,
                (ici ? "" : s.machine() + " · ") + s.hote() + ":" + s.portRmi());
        if (!ici) {
            Toast.succes(this, "Serveur trouvé sur le réseau",
                    s.machine() + " (" + s.hote() + ") : tous les espaces s'y connectent.");
        }
        suivreMarche();
    }

    private void demarrerServeur() {
        demarrer.setEnabled(false);
        if (!Reseau.estLocale(hote())) {
            // L'adresse affichée était celle d'un autre serveur : on héberge avec la nôtre.
            hote.setText(Reseau.adresseLocale());
            bourse = null;
        }
        String h = hote();
        int p = port();
        long ms = ((Integer) periode.getValue()).longValue();
        enLigne("Démarrage…", Theme::texteDiscret, true, null);
        Ui.enFond(this, () -> {
            ServeurBourse.demarrer(p, h, ms);
            return null;
        }, r -> {
            enLigne("En ligne", Theme::hausse, true, h + ":" + p);
            demarrer.setText("Serveur démarré");
            hote.setEditable(false);
            port.setEnabled(false);
            periode.setEnabled(false);
            rechercher.setEnabled(false);
            carteQr.definir(ServeurBourse.adresseWeb());
            afficherMotDePasseAdmin();
            Toast.succes(this, "Serveur démarré", ServeurBourse.adresseWeb() != null
                    ? "Accessible sur le réseau : postes Java via " + h + ", navigateurs via " + ServeurBourse.adresseWeb() + "."
                    : "Marché, BanqueAlpha et CreditNord sont en ligne sur le port " + p + ".");
            suivreMarche();
        }, ex -> {
            demarrer.setEnabled(true);
            if (ex instanceof ExportException) {
                enLigne("Existant", Theme::ambre, false, "port " + p + " déjà utilisé");
                carteQr.definir("http://" + h + ":" + Reseau.PORT_WEB);
                Toast.info(this, "Un serveur tourne déjà sur le port " + p, "Tous les espaces s'y connecteront.");
                suivreMarche();
            } else {
                enLigne("Échec", Theme::baisse, false, "démarrage impossible");
                Ui.erreur(this, ex);
            }
        });
    }

    /** Mot de passe de l'administration, discret, sous l'adresse du serveur (barre latérale). */
    private void afficherMotDePasseAdmin() {
        String mdp = ServeurBourse.motDePasseAdmin();
        if (mdp == null) {
            motDePasseAdmin.setText(" ");
            motDePasseAdmin.setToolTipText(null);
            return;
        }
        motDePasseAdmin.setText("Admin : " + mdp);
        motDePasseAdmin.setToolTipText("Mot de passe administrateur de ce serveur — cliquer pour ouvrir l'administration");
    }

    /** Alimente le bandeau défilant (commun à tous les écrans) avec les cours du serveur choisi. */
    private void suivreMarche() {
        if (suiviEnCours || app == null) {
            return;
        }
        suiviEnCours = true;
        String h = hote();
        int p = port();
        Ui.enFond(this, () -> {
            try {
                if (bourse == null) {
                    bourse = (BourseService) Reseau.registre(h, p).lookup(BourseService.NOM_REGISTRE);
                }
                return bourse.listerTitres();
            } catch (Exception e) {
                bourse = null;
                throw e;
            } finally {
                suiviEnCours = false;
            }
        }, titres -> {
            app.bandeau().mettreAJour(titres);
            if (!carteQr.definie()) {
                carteQr.definir("http://" + h + ":" + Reseau.PORT_WEB);
            }
        }, ex -> { });
    }

    // ------------------------------------------------------------------ journal

    /** Recopie la sortie standard (journaux du serveur) dans le journal, colorée. */
    private void rediriger() {
        PrintStream console = System.out;
        OutputStream versJournal = new OutputStream() {
            private final ByteArrayOutputStream tampon = new ByteArrayOutputStream();

            @Override
            public synchronized void write(int b) {
                console.write(b);
                if (b == '\n') {
                    String ligne = tampon.toString(StandardCharsets.UTF_8);
                    tampon.reset();
                    SwingUtilities.invokeLater(() -> ajouterLigne(ligne));
                } else {
                    tampon.write(b);
                }
            }

            @Override
            public void flush() {
                console.flush();
            }
        };
        PrintStream flux = new PrintStream(versJournal, true, StandardCharsets.UTF_8);
        System.setOut(flux);
        System.setErr(flux);
    }

    private void ajouterLigne(String ligne) {
        StyledDocument doc = journal.getStyledDocument();
        try {
            SimpleAttributeSet source = new SimpleAttributeSet();
            SimpleAttributeSet texte = new SimpleAttributeSet(); // couleur par défaut : suit le thème
            String corps = ligne;
            if (ligne.startsWith("[") && ligne.indexOf(']') > 0) {
                String tag = ligne.substring(0, ligne.indexOf(']') + 1);
                corps = ligne.substring(tag.length());
                StyleConstants.setForeground(source, tag.contains("Marché") ? Theme.accent()
                        : tag.contains("Base") ? Theme.ambre()
                        : tag.contains("Web") ? Theme.hausse()
                        : new Color(0x06B6D4));
                StyleConstants.setBold(source, true);
                doc.insertString(doc.getLength(), tag, source);
            }
            if (corps.contains("ACHAT")) {
                StyleConstants.setForeground(texte, Theme.hausse());
            } else if (corps.contains("VENTE")) {
                StyleConstants.setForeground(texte, Theme.baisse());
            } else if (corps.contains("Coupon") || corps.contains("coupon")) {
                StyleConstants.setForeground(texte, Theme.ambre());
            }
            doc.insertString(doc.getLength(), corps + "\n", texte);
            if (doc.getLength() > 200_000) {
                doc.remove(0, doc.getLength() - 150_000);
            }
            journal.setCaretPosition(doc.getLength());
        } catch (BadLocationException ignored) {
            // impossible : on écrit toujours en fin de document
        }
    }
}
