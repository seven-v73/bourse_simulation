package bourse.gui;

import bourse.commun.BanqueService;
import bourse.reseau.Reseau;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.rmi.registry.Registry;
import java.util.ArrayList;
import java.util.List;

/**
 * Connexion d'un client, intégrée à l'espace client : choix de la banque sous forme de
 * cartes, identifiants, comptes de démo, ouverture d'un compte. Les banques sont lues sur
 * le serveur à l'arrivée sur l'écran ; s'il est injoignable, un état d'erreur propose de
 * réessayer ou de revenir à l'accueil.
 */
final class FormulaireConnexion extends JPanel {

    /** Une banque proposée par le serveur. */
    record Offre(String nom, String conditions, BanqueService service) {
    }

    /** Ce qui se passe une fois connecté. */
    interface Connexion {
        void connecte(Offre offre, String jeton, String nouveauClient);
    }

    private final Connexion suite;
    private final CardLayout etats = new CardLayout();
    private final EtatVide attente;
    private final JPanel grille = Ui.transparent(new GridLayout(1, 1, 10, 0));
    private final JPanel secousse = Ui.transparent(new BorderLayout());
    private final List<CarteBanque> cartes = new ArrayList<>();
    private List<Offre> offres = List.of();
    private String serveurCharge;

    private final JTextField identifiant = new JTextField("alice");
    private final JPasswordField motDePasse = new JPasswordField("alice");
    private final JTextField nom = new JTextField();
    private final JLabel erreur = new JLabel(" ");
    private final JButton connexion = Ui.boutonPrincipal("Se connecter", null, Theme.accent());
    private final JLabel titreIdentifiants = Ui.titre("Identifiants", 13.5f);
    private final JButton bascule = new JButton();
    private final JLabel texteBascule = Ui.discret("Pas encore de compte ?", 12.5f);
    private final JPanel demos = Ui.ligne(6, Ui.discret("Démo :", 12f));
    private boolean inscription;
    private int choisie;
    private String hote;
    private int port;

    FormulaireConnexion(Runnable versAccueil, Connexion suite) {
        this.suite = suite;
        setLayout(etats);
        setOpaque(false);
        attente = new EtatVide("banque", this::charger, versAccueil);
        add(attente, "attente");
        add(formulaire(), "formulaire");
    }

    private JPanel formulaire() {
        Surface carte = new Surface(new GridBagLayout()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(480, super.getPreferredSize().height); // largeur fixe, hauteur selon le mode
            }
        };
        carte.setBorder(BorderFactory.createEmptyBorder(26, 30, 26, 30));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 8, 0);
        carte.add(Ui.titre("Choisissez votre banque", 13.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        carte.add(grille, c);

        identifiant.putClientProperty("JTextField.placeholderText", "Identifiant");
        identifiant.putClientProperty("JTextField.leadingIcon", Theme.icone("utilisateur", 16));
        motDePasse.putClientProperty("JTextField.placeholderText", "Mot de passe");
        motDePasse.putClientProperty("JTextField.leadingIcon", Theme.icone("cadenas", 16));
        nom.putClientProperty("JTextField.placeholderText", "Nom complet");
        nom.putClientProperty("JTextField.leadingIcon", Theme.icone("utilisateur", 16));
        for (JTextField f : new JTextField[]{nom, identifiant, motDePasse}) {
            f.putClientProperty("FlatLaf.style", (f == motDePasse ? "showRevealButton: true;" : "") + "margin: 7,8,7,8");
            f.addActionListener(e -> valider()); // Entrée valide le formulaire
        }
        c.gridy++;
        c.insets = new Insets(20, 0, 8, 0);
        carte.add(titreIdentifiants, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 8, 0);
        carte.add(nom, c);
        c.gridy++;
        carte.add(identifiant, c);
        c.gridy++;
        carte.add(motDePasse, c);
        c.gridy++;
        carte.add(demos, c);

        erreur.setForeground(Theme.baisse());
        Theme.surChangement(() -> erreur.setForeground(Theme.baisse()));
        erreur.setFont(Theme.police(Font.PLAIN, 12.5f));
        c.gridy++;
        c.insets = new Insets(4, 0, 4, 0);
        carte.add(erreur, c);
        c.gridy++;
        c.insets = new Insets(6, 0, 0, 0);
        carte.add(connexion, c);

        bascule.putClientProperty("JButton.buttonType", "borderless");
        bascule.setFont(Theme.police(Font.BOLD, 12.5f));
        bascule.setForeground(Theme.accent());
        bascule.addActionListener(e -> basculerMode());
        JPanel ligneBascule = Ui.transparent(new FlowLayout(FlowLayout.CENTER, 2, 0));
        ligneBascule.add(texteBascule);
        ligneBascule.add(bascule);
        c.gridy++;
        c.insets = new Insets(10, 0, 0, 0);
        carte.add(ligneBascule, c);
        appliquerMode();
        connexion.addActionListener(e -> valider());

        // Carte centrée au milieu de l'écran.
        secousse.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        secousse.add(carte);
        JPanel centre = Ui.transparent(new GridBagLayout());
        centre.add(secousse);
        return centre;
    }

    /** Arrivée sur l'écran : (re)lit les banques si le serveur a changé ou n'a pas répondu. */
    void preparer(String hote, int port) {
        this.hote = hote;
        this.port = port;
        if (!(hote + ":" + port).equals(serveurCharge) || offres.isEmpty()) {
            charger();
        } else {
            (identifiant.getText().isEmpty() ? identifiant : motDePasse).requestFocusInWindow();
        }
    }

    /** Après une déconnexion : formulaire propre, prêt pour un autre client. */
    void reinitialiser() {
        connexion.setEnabled(true);
        if (inscription) {
            basculerMode();
        }
        motDePasse.setText("");
        erreur.setText(" ");
    }

    private void charger() {
        String h = hote;
        int p = port;
        attente.chargement("Connexion au serveur " + h + ":" + p + "…");
        etats.show(this, "attente");
        Ui.enFond(this, () -> {
            Registry registre = Reseau.registre(h, p);
            List<Offre> res = new ArrayList<>();
            for (String n : registre.list()) {
                if (n.startsWith(BanqueService.PREFIXE_REGISTRE)) {
                    BanqueService b = (BanqueService) registre.lookup(n);
                    String conditions = b.conditions();
                    res.add(new Offre(b.getNom(), conditions.substring(conditions.indexOf('—') + 1).trim(), b));
                }
            }
            return res;
        }, res -> {
            if (res.isEmpty()) {
                attente.erreur("Aucune banque sur ce serveur", "Le serveur " + h + ":" + p + " ne propose aucune banque.");
                return;
            }
            serveurCharge = h + ":" + p;
            offres = res;
            construireCartes();
            etats.show(this, "formulaire");
            identifiant.requestFocusInWindow();
        }, ex -> attente.erreur("Serveur injoignable",
                "Impossible de joindre " + h + ":" + p + ". Démarrez le serveur depuis l'accueil, "
                        + "ou rejoignez un serveur du réseau avec « Rechercher »."));
    }

    private void construireCartes() {
        grille.removeAll();
        cartes.clear();
        grille.setLayout(new GridLayout(1, offres.size(), 10, 0));
        for (int i = 0; i < offres.size(); i++) {
            CarteBanque carte = new CarteBanque(i, offres.get(i));
            cartes.add(carte);
            grille.add(carte);
        }
        demos.removeAll();
        demos.add(Ui.discret("Démo :", 12f));
        demo("alice", 0);
        demo("bob", 0);
        demo("claire", offres.size() > 1 ? 1 : 0);
        choisir(Math.min(choisie, offres.size() - 1));
        grille.revalidate();
        demos.revalidate();
    }

    private void demo(String id, int banque) {
        JButton b = Ui.puce(id);
        b.addActionListener(e -> {
            identifiant.setText(id);
            motDePasse.setText(id);
            choisir(banque);
        });
        demos.add(b);
    }

    private void choisir(int i) {
        choisie = i;
        for (CarteBanque c : cartes) {
            c.selection = c.index == i;
            c.repaint();
        }
    }

    private void basculerMode() {
        inscription = !inscription;
        if (inscription) {
            identifiant.setText("");
            motDePasse.setText("");
        }
        appliquerMode();
        revalidate();
        (inscription ? nom : identifiant).requestFocusInWindow();
    }

    private void appliquerMode() {
        nom.setVisible(inscription);
        demos.setVisible(!inscription);
        titreIdentifiants.setText(inscription ? "Nouveau compte" : "Identifiants");
        connexion.setText(inscription ? "Ouvrir mon compte · 10 000 € offerts" : "Se connecter");
        texteBascule.setText(inscription ? "Déjà client ?" : "Pas encore de compte ?");
        bascule.setText(inscription ? "Se connecter" : "Ouvrir un compte");
        erreur.setText(" ");
    }

    private void valider() {
        if (!connexion.isEnabled() || offres.isEmpty()) {
            return;
        }
        Offre offre = offres.get(choisie);
        String id = identifiant.getText().trim();
        String mdp = new String(motDePasse.getPassword());
        String nomClient = nom.getText().trim();
        boolean creation = inscription;
        connexion.setEnabled(false);
        connexion.setText(creation ? "Ouverture du compte…" : "Connexion…");
        Ui.enFond(this, () -> creation
                ? offre.service().inscrire(id, nomClient, mdp)
                : offre.service().connecter(id, mdp), jeton -> {
            connexion.setEnabled(true);
            appliquerMode();
            suite.connecte(offre, jeton, creation ? nomClient : null);
        }, ex -> {
            connexion.setEnabled(true);
            appliquerMode();
            erreur.setText(Ui.message(ex));
            secouer();
        });
    }

    /** Petite secousse horizontale de la carte en cas d'erreur. */
    private void secouer() {
        Anim.animer(420, t -> {
            int dx = (int) (Math.sin(t * Math.PI * 6) * 10 * (1 - t));
            secousse.setBorder(BorderFactory.createEmptyBorder(0, 10 + dx, 0, 10 - dx));
            secousse.revalidate();
        }, () -> {
            secousse.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            secousse.revalidate();
        });
    }

    /** Carte de sélection d'une banque. */
    private final class CarteBanque extends Surface {
        private final int index;
        private boolean selection;

        CarteBanque(int index, Offre offre) {
            super(new BorderLayout(0, 4));
            this.index = index;
            interactive();
            JLabel n = Ui.titre(offre.nom(), 14f);
            n.setIcon(Theme.icone("banque", 16));
            n.setIconTextGap(8);
            add(n, BorderLayout.NORTH);
            add(Ui.discret("<html>" + offre.conditions().replace(" par ordre", "").replace(" (", "<br>(") + "</html>", 11.5f), BorderLayout.CENTER);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    choisir(CarteBanque.this.index);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (selection) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.alpha(Theme.accent(), 30));
                g.fillRoundRect(0, 1, getWidth() - 1, getHeight() - 4, ARC, ARC);
                g.setColor(Theme.accent());
                g.setStroke(new java.awt.BasicStroke(2f));
                g.drawRoundRect(1, 2, getWidth() - 3, getHeight() - 6, ARC, ARC);
                g.dispose();
            }
        }
    }
}
