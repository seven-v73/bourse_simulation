package bourse.gui;

import bourse.serveur.ServeurBourse;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagLayout;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Point d'entrée unique et fenêtre unique de l'application.
 *
 * <p>Tous les espaces (accueil et serveur, client bancaire, gros porteur, salle de marché,
 * administration)
 * s'affichent dans cette fenêtre : barre latérale permanente, en-tête commun avec bouton
 * « Retour » (aussi Alt+←), historique de navigation. Aucune autre fenêtre ne s'ouvre.</p>
 *
 * <ul>
 *   <li>sans argument : rejoint le serveur Cotalis trouvé sur le réseau local, ou à défaut
 *       démarre un serveur sur cette machine ;</li>
 *   <li>{@code --distant hôte [port]} : relié à un serveur distant ;</li>
 *   <li>{@code serveur [port] [hôte] [période_ms]} : serveur seul, sans interface.</li>
 * </ul>
 */
public final class Lanceur extends JFrame {


    private final Bandeau bandeau = new Bandeau();
    private final Pages pages = new Pages();
    private final Map<String, Ecran> ecrans = new LinkedHashMap<>();
    private final Map<String, String> sections = new LinkedHashMap<>();
    private final Navigation nav = new Navigation(id -> ecrans.get(id).sousPage() == null);
    private boolean enNavigation;

    private final BarreLaterale barre;
    private final JButton retour = Ui.boutonIcone("retour", "Retour  (Alt+←)");
    private final JLabel titre = Ui.titre(" ", 22f);
    private final JLabel sousTitre = Ui.discret(" ", 13f);
    private final JPanel actions = Ui.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private List<JComponent> actionsAffichees = List.of();

    private final EcranAccueil accueil;

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equalsIgnoreCase("serveur")) {
            String[] reste = new String[args.length - 1];
            System.arraycopy(args, 1, reste, 0, reste.length);
            ServeurBourse.main(reste);
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("local")) {
            String[] reste = new String[args.length - 1];
            System.arraycopy(args, 1, reste, 0, reste.length);
            bourse.serveur.SimulationLocale.main(reste);
            return;
        }
        boolean distant = args.length > 1 && args[0].equalsIgnoreCase("--distant");
        SwingUtilities.invokeLater(() -> {
            Marque.installer();
            Theme.installer();
            Lanceur l = new Lanceur();
            l.setVisible(true);
            if (distant) {
                l.accueil.distant(args[1], args.length > 2 ? Integer.parseInt(args[2]) : 1099);
            } else {
                l.accueil.demarrageAutomatique();
            }
        });
    }

    private Lanceur() {
        super(Marque.NOM);
        setDefaultCloseOperation(EXIT_ON_CLOSE);

        accueil = new EcranAccueil();
        barre = new BarreLaterale(BarreLaterale.logo(Marque.NOM, "Simulation boursière"), this::aller);
        enregistrer("accueil", "Accueil", "accueil", accueil);
        enregistrer("client", "Espace client", "banque", new EcranClient());
        enregistrer("porteur", "Gros porteur", "eclair", new EcranGrosPorteur());
        enregistrer("marche", "Salle de marché", "graphique", new EcranMarche());
        enregistrer("admin", "Administration", "cadenas", new EcranAdministration());

        JButton theme = Ui.boutonSecondaire("Changer de thème", Theme.sombre() ? "soleil" : "lune");
        theme.addActionListener(e -> Theme.basculer());
        Theme.surChangement(() -> theme.setIcon(Theme.icone(Theme.sombre() ? "soleil" : "lune", 16)));
        barre.ajouterPied(accueil.resumeServeur());
        barre.ajouterPied(theme);

        // En-tête commun : retour, titre et sous-titre de l'écran, actions de l'écran.
        retour.addActionListener(e -> retour());
        retour.setEnabled(false);
        JPanel blocRetour = Ui.transparent(new GridBagLayout());
        blocRetour.add(retour);
        JPanel textes = Ui.transparent(new BorderLayout(0, 2));
        textes.add(titre, BorderLayout.NORTH);
        textes.add(sousTitre, BorderLayout.SOUTH);
        JPanel entete = Ui.transparent(new BorderLayout(12, 0));
        entete.add(blocRetour, BorderLayout.WEST);
        entete.add(textes, BorderLayout.CENTER);
        JPanel blocActions = Ui.transparent(new GridBagLayout());
        blocActions.add(actions);
        entete.add(blocActions, BorderLayout.EAST);
        entete.setPreferredSize(new Dimension(0, 52));

        JPanel contenu = Ui.transparent(new BorderLayout(0, 18));
        Ui.marge(contenu, 18, 24, 20, 24);
        contenu.add(entete, BorderLayout.NORTH);
        contenu.add(pages, BorderLayout.CENTER);

        JPanel centre = new JPanel(new BorderLayout());
        centre.add(barre, BorderLayout.WEST);
        centre.add(contenu, BorderLayout.CENTER);
        JPanel racine = new JPanel(new BorderLayout());
        racine.add(bandeau, BorderLayout.NORTH);
        racine.add(centre, BorderLayout.CENTER);
        setContentPane(racine);

        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, InputEvent.ALT_DOWN_MASK), "retour");
        getRootPane().getActionMap().put("retour", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                retour();
            }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                ecrans.values().forEach(Ecran::liberer);
            }
        });

        afficher("accueil");
        dimensionner();
    }

    private void enregistrer(String id, String libelle, String icone, Ecran ecran) {
        ecran.app = this;
        ecrans.put(id, ecran);
        sections.put(id, libelle);
        pages.ajouter(id, ecran);
        barre.ajouter(id, libelle, icone);
    }

    /** Fenêtre confortable, sans dépasser l'écran (sinon plein écran). */
    private void dimensionner() {
        Rectangle ecran = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int l = Math.min(1480, ecran.width - 40);
        int h = Math.min(920, ecran.height - 40);
        setMinimumSize(new Dimension(Math.min(1200, ecran.width), Math.min(740, ecran.height)));
        setSize(Math.max(l, getMinimumSize().width), Math.max(h, getMinimumSize().height));
        setLocationRelativeTo(null);
        if (ecran.width < 1240 || ecran.height < 780) {
            setExtendedState(MAXIMIZED_BOTH);
        }
    }

    // ------------------------------------------------------------------ navigation

    /**
     * Ouvre un écran ({@code "client"}) ou une de ses sous-pages ({@code "client/marche"}) ;
     * l'écran quitté est retenu pour le bouton « Retour ».
     */
    void aller(String chemin) {
        String cible = nav.aller(chemin);
        if (cible != null) {
            afficher(cible);
        }
    }

    /** Revient à l'écran (ou à l'onglet) précédent. */
    void retour() {
        String precedent = nav.retour();
        if (precedent != null) {
            afficher(precedent);
        } else {
            majRetour();
        }
    }

    /** Un écran a changé d'onglet de lui-même : on retient l'ancien pour « Retour ». */
    void sousPageChangee(Ecran e) {
        if (enNavigation || nav.courant() == null || ecran(nav.courant()) != e) {
            return;
        }
        if (nav.sousPageChangee(chemin(e))) {
            majRetour();
        }
    }

    /** L'écran a modifié son titre, son sous-titre ou ses actions. */
    void enteteChangee(Ecran e) {
        String courant = nav.courant();
        if (courant == null || ecran(courant) != e) {
            return;
        }
        titre.setText(e.titre());
        sousTitre.setText(e.sousTitre());
        if (!e.actions().equals(actionsAffichees)) {
            actionsAffichees = e.actions();
            actions.removeAll();
            actionsAffichees.forEach(actions::add);
            actions.revalidate();
            actions.repaint();
        }
        String section = sections.get(id(courant));
        setTitle(Marque.NOM + " — " + (section.equals(e.titre()) ? section : section + " · " + e.titre()));
    }

    /** Pastille d'activité dans la barre latérale (session ouverte, stratégie active...). */
    void indiquer(String id, Supplier<Color> couleur) {
        barre.indiquer(id, couleur);
    }

    Bandeau bandeau() {
        return bandeau;
    }

    String hote() {
        return accueil.hote();
    }

    int port() {
        return accueil.port();
    }

    private void afficher(String chemin) {
        Ecran e = ecran(chemin);
        Ecran ancien = nav.courant() == null ? null : ecran(nav.courant());
        enNavigation = true;
        try {
            if (ancien != null && ancien != e) {
                ancien.quitter();
            }
            if (ancien != e) {
                pages.afficher(id(chemin));
            }
            nav.affiche(chemin);
            barre.marquer(id(chemin));
            e.afficher(chemin.contains("/") ? chemin.substring(chemin.indexOf('/') + 1) : null);
            nav.affiche(chemin(e));
        } finally {
            enNavigation = false;
        }
        enteteChangee(e);
        majRetour();
    }

    private void majRetour() {
        retour.setEnabled(nav.peutRevenir());
        String precedent = nav.precedent();
        retour.setToolTipText(precedent == null ? "Retour" : "Retour : " + sections.get(id(precedent)) + "  (Alt+←)");
    }

    private String chemin(Ecran e) {
        String id = ecrans.entrySet().stream().filter(x -> x.getValue() == e).findFirst().orElseThrow().getKey();
        String sous = e.sousPage();
        return sous == null ? id : id + "/" + sous;
    }

    private Ecran ecran(String chemin) {
        return ecrans.get(id(chemin));
    }

    private static String id(String chemin) {
        return Navigation.id(chemin);
    }
}
