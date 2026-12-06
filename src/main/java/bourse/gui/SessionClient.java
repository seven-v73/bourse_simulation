package bourse.gui;

import bourse.reseau.Reseau;
import bourse.commun.BanqueService;
import bourse.commun.EngagementTerme;
import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.Evolution;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCompte;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;
import bourse.commun.PositionInfo;
import bourse.commun.Sens;
import bourse.commun.SessionExpiree;
import bourse.commun.TypeOrdre;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.rmi.NoSuchObjectException;
import java.rmi.server.UnicastRemoteObject;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static bourse.gui.ModeleTable.Format.BADGE;
import static bourse.gui.ModeleTable.Format.CODE;
import static bourse.gui.ModeleTable.Format.DISCRET;
import static bourse.gui.ModeleTable.Format.ENTIER;
import static bourse.gui.ModeleTable.Format.EUROS;
import static bourse.gui.ModeleTable.Format.SIGNE_EUROS;
import static bourse.gui.ModeleTable.Format.SPARK;
import static bourse.gui.ModeleTable.Format.TEXTE;
import static bourse.gui.ModeleTable.col;
import static bourse.gui.ModeleTable.flash;

/**
 * Session d'un client connecté, affichée dans l'espace client : tableau de bord en temps
 * réel (rappel RMI), marché, ordres et engagements à terme, graphique des composantes,
 * messagerie et opérations sur le compte (onglets de l'en-tête), et panneau d'ordres
 * toujours visible (au marché, à cours limité, stop ou à terme). Les opérations sur le
 * compte se font sur place, sans fenêtre.
 */
final class SessionClient extends JPanel {

    private static final String[] ONGLETS = {"tableau", "marche", "ordres", "composantes", "messages", "compte"};
    private static final int ONGLET_MESSAGES = 4;

    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("dd/MM  HH:mm:ss");

    /** Une ligne du tableau des positions : la position et le portefeuille qui la contient. */
    private record Ligne(String portefeuille, PositionInfo position) {
    }

    private final EcranClient ecran;
    private final BanqueService banque;
    private final String jeton;
    private final String nomBanque;
    private String titulaire = "";
    private final HistoriqueCours historique = new HistoriqueCours();

    // Tableau de bord
    private final CarteKpi kpiTotal = new CarteKpi("Valeur totale", "portefeuille", Theme::accent, Ui::euros, true);
    private final CarteKpi kpiLiquidites = new CarteKpi("Liquidités", "pieces", () -> new Color(0x06B6D4), Ui::euros, false);
    private final CarteKpi kpiTitres = new CarteKpi("Valeur des titres", "graphique", () -> new Color(0x8B5CF6), Ui::euros, false);
    private final CarteKpi kpiPlusValue = new CarteKpi("Plus-value latente", "tendance", Theme::hausse,
            v -> (v > 0 ? "+" : "") + Ui.euros(v), false);
    private double valeurOuverture = Double.NaN;

    private final ModeleTable<Ligne> modelePositions = new ModeleTable<>(
            l -> l.portefeuille() + "/" + l.position().code(),
            col("Portefeuille", DISCRET, Ligne::portefeuille),
            col("Titre", CODE, l -> l.position().code()),
            col("Tendance", SPARK, l -> historique.derniers(l.position().code(), 40)),
            col("Quantité", ENTIER, l -> l.position().quantite()),
            flash("Cours", EUROS, l -> l.position().coursActuel()),
            flash("Valeur", EUROS, l -> l.position().valeur()),
            col("Prix de revient", EUROS, l -> l.position().prixRevient()),
            col("+/- value", SIGNE_EUROS, l -> l.position().plusValue()),
            col("Perf.", BADGE, l -> l.position().plusValuePourcent()));
    private final JTable tablePositions = modelePositions.creerTable();
    private final Donut repartition = new Donut();

    private final ModeleTable<Operation> modeleOperations = new ModeleTable<>(null,
            col("Date", DISCRET, o -> HORODATAGE.format(o.date())),
            col("Opération", TEXTE, Operation::libelle),
            col("Montant", SIGNE_EUROS, Operation::montant));
    private final GraphiqueEvolution evolution = new GraphiqueEvolution();
    private final JLabel evolutionVariation = new JLabel(" ");

    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    private final ModeleTable<OrdreEnAttente> modeleAttente = new ModeleTable<>(o -> String.valueOf(o.id()),
            col("N°", DISCRET, o -> "#" + o.id()),
            col("Type", TEXTE, o -> o.type().libelle()),
            col("Sens", TEXTE, o -> o.sens() == Sens.ACHAT ? "Achat" : "Vente"),
            col("Titre", CODE, OrdreEnAttente::code),
            col("Quantité", ENTIER, OrdreEnAttente::quantite),
            col("Prix", EUROS, OrdreEnAttente::prix),
            col("Cours actuel", EUROS, o -> {
                InfoTitre t = historique.info(o.code());
                return t == null ? null : t.cours();
            }),
            col("Portefeuille", DISCRET, OrdreEnAttente::portefeuille),
            col("Placé le", DISCRET, o -> HEURE.format(o.creeLe())));
    private final JTable tableAttente = modeleAttente.creerTable();
    private final JButton annulerOrdre = Ui.boutonSecondaire("Annuler l'ordre", "croix");
    private final JLabel attenteVide = Ui.discret("Aucun ordre en attente. Choisissez « Limite » ou « Stop » "
            + "dans le panneau d'ordres pour en placer un.", 12.5f);
    /** Ordres en attente connus au dernier état reçu, et ceux que l'on vient d'annuler soi-même. */
    private Set<Long> ordresConnus;
    private final Set<Long> annulesIci = new HashSet<>();
    private int tics;

    private final ModeleTable<EngagementTerme> modeleEngagements = new ModeleTable<>(e -> String.valueOf(e.id()),
            col("N°", DISCRET, e -> "#" + e.id()),
            col("Sens", TEXTE, e -> e.sens() == Sens.ACHAT ? "Achat" : "Vente"),
            col("Titre", CODE, EngagementTerme::code),
            col("Quantité", ENTIER, EngagementTerme::quantite),
            col("Prix", EUROS, EngagementTerme::prix),
            col("Frais", EUROS, EngagementTerme::frais),
            col("Règlement", SIGNE_EUROS, EngagementTerme::montant),
            col("Portefeuille", DISCRET, EngagementTerme::portefeuille),
            col("Passé le", DISCRET, EngagementTerme::dateSimulee),
            col("Échéance", TEXTE, e -> "fin " + e.echeanceLibelle()));
    private final JLabel engagementsVide = Ui.discret("Aucun engagement à terme. Choisissez « À terme » dans le panneau "
            + "d'ordres : exécution immédiate, règlement en fin de mois simulé.", 12.5f);
    private final JLabel engagementsTotal = Ui.discret(" ", 12f);
    private JPanel carteEngagements;

    private final PanneauMarche marche = new PanneauMarche(historique);
    private final PageComposantes pageComposantes = new PageComposantes(this);
    private final PageMessages pageMessages = new PageMessages(this);
    private final PageCompte pageCompte = new PageCompte(this);
    private final Pages pages = new Pages();
    private final Segmente onglets = new Segmente(new String[]{"Tableau", "Marché", "Ordres", "Graphique", "Messages", "Compte"},
            Theme::accent, Theme::accent, Theme::accent, Theme::accent, Theme::accent, Theme::accent);
    private final PastilleStatut direct = new PastilleStatut();
    private final JButton deconnexion = Ui.boutonIcone("sortie", "Se déconnecter");
    /** Avertissement visible tant que le compte est débiteur. */
    private final JPanel alerteDebiteur = new JPanel(new BorderLayout(12, 0)) {
        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Theme.alpha(Theme.baisse(), Theme.sombre() ? 40 : 26));
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g.setColor(Theme.alpha(Theme.baisse(), 150));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g.dispose();
        }
    };
    private final JLabel alerteTitre = new JLabel(" ");
    private final JLabel alerteTexte = Ui.paragraphe(" ", 12f);
    private int nonLus = -1;

    // Ordres
    private final Segmente sens = new Segmente(new String[]{"Acheter", "Vendre"}, Theme::boutonHausse, Theme::boutonBaisse);
    private final DefaultComboBoxModel<String> portefeuilles = new DefaultComboBoxModel<>();
    private final DefaultComboBoxModel<String> titres = new DefaultComboBoxModel<>();
    private final Segmente type = new Segmente(new String[]{"Marché", "Limite", "Stop", "À terme"},
            Theme::accent, Theme::accent, Theme::accent, () -> new Color(0x8B5CF6));
    private final JSpinner quantite = Ui.spinner(10, 1, 100_000_000, 1);
    private final JLabel libellePrix = Ui.discret("Prix limite (€)", 12.5f);
    private final JTextField prix = new JTextField();
    private final JLabel noteOrdre = Ui.discret("Hors frais de courtage de la banque", 11.5f);
    private final JLabel recapCours = new JLabel("—");
    private final JLabel recapMontant = new JLabel("—");
    private final JLabel recapDispoLibelle = Ui.discret("Disponible", 12.5f);
    private final JLabel recapDispo = new JLabel("—");
    private final JButton envoyer = Ui.boutonPrincipal("Acheter", null, Theme.boutonHausse());
    private final JTextField montantFonds = new JTextField();
    private final JTextField nomPortefeuille = new JTextField();

    private EtatCompte dernierEtat;
    private final Timer rafraichissement;
    private volatile boolean coursEnCours;
    private volatile ObservateurCompte souche;
    private ObservateurCompte observateur;

    SessionClient(EcranClient ecran, BanqueService banque, String jeton, String nomBanque) {
        super(new BorderLayout(18, 0));
        setOpaque(false);
        this.ecran = ecran;
        this.banque = banque;
        this.jeton = jeton;
        this.nomBanque = nomBanque;

        pages.ajouter("tableau", pageTableauDeBord());
        pages.ajouter("marche", marche);
        pages.ajouter("ordres", pageOrdres());
        pages.ajouter("composantes", pageComposantes);
        pages.ajouter("messages", pageMessages);
        pages.ajouter("compte", pageCompte);
        JPanel centre = Ui.transparent(new BorderLayout(0, 14));
        centre.add(alerteDebiteur(), BorderLayout.NORTH);
        centre.add(pages, BorderLayout.CENTER);
        add(centre, BorderLayout.CENTER);
        add(colonneOrdres(), BorderLayout.EAST);

        onglets.setFont(Theme.police(Font.BOLD, 13f));
        onglets.setPreferredSize(new Dimension(600, 38));
        onglets.surChangement(i -> {
            pages.afficher(ONGLETS[i]);
            chargerOnglet(ONGLETS[i]);
            majEntete();
            ecran.sousPageChangee();
        });
        direct.setEtat("Connexion…", Theme::texteDiscret, false);
        deconnexion.addActionListener(e -> ecran.deconnecter());

        tablePositions.getSelectionModel().addListSelectionListener(e -> {
            int l = tablePositions.getSelectedRow();
            if (!e.getValueIsAdjusting() && l >= 0) {
                Ligne ligne = modelePositions.ligne(tablePositions.convertRowIndexToModel(l));
                portefeuilles.setSelectedItem(ligne.portefeuille());
                selectionnerTitre(ligne.position().code());
            }
        });
        marche.surSelection(this::selectionnerTitre);
        rafraichissement = new Timer(1000, e -> {
            rafraichirCours();
            if (++tics % 10 == 0) {
                rafraichirEvolution();
            }
            String o = onglet();
            if (o.equals("composantes") && tics % 4 == 0) {
                pageComposantes.charger();
            } else if (o.equals("compte") && tics % 10 == 5) {
                pageCompte.chargerConsultation();
            }
        });
    }

    /** Chargement des données d'un onglet à son ouverture. */
    private void chargerOnglet(String nom) {
        switch (nom) {
            case "ordres" -> rafraichirOperations();
            case "composantes" -> pageComposantes.charger();
            case "messages" -> pageMessages.charger();
            case "compte" -> pageCompte.chargerConsultation();
            default -> { }
        }
    }

    private JComponent alerteDebiteur() {
        alerteDebiteur.setOpaque(false);
        alerteDebiteur.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
        JLabel icone = new JLabel(Theme.icone("erreur", 20, Theme.baisse()));
        alerteTitre.setFont(Theme.police(Font.BOLD, 13f));
        alerteTexte.putClientProperty("FlatLaf.style", null);
        JPanel textes = Ui.transparent(new BorderLayout(0, 2));
        textes.add(alerteTitre, BorderLayout.NORTH);
        textes.add(alerteTexte, BorderLayout.CENTER);
        JButton deposer = Ui.puce("Faire un dépôt");
        deposer.addActionListener(e -> montantFonds.requestFocusInWindow());
        JButton messages = Ui.puce("Voir les messages");
        messages.addActionListener(e -> ouvrirOnglet("messages"));
        alerteDebiteur.add(icone, BorderLayout.WEST);
        alerteDebiteur.add(textes, BorderLayout.CENTER);
        JPanel boutons = Ui.transparent(new java.awt.GridBagLayout());
        boutons.add(Ui.ligne(6, deposer, messages));
        alerteDebiteur.add(boutons, BorderLayout.EAST);
        alerteDebiteur.setVisible(false);
        return alerteDebiteur;
    }

    private void majAlerte(EtatCompte e) {
        boolean debiteur = e.joursDebiteur() >= 0;
        if (debiteur) {
            long j = e.joursDebiteur();
            String depuis = j == 0 ? "depuis aujourd'hui" : "depuis " + j + " jour" + (j > 1 ? "s" : "") + " de bourse";
            boolean depasse = -e.liquidites() > e.decouvertAutorise() + 0.005;
            alerteTitre.setText("Compte débiteur " + depuis + " : solde de " + Ui.euros(e.liquidites()));
            alerteTitre.setForeground(Theme.baisse());
            alerteTexte.setText((e.decouvertAutorise() > 0 ? "Découvert autorisé : " + Ui.euros(e.decouvertAutorise())
                    + (depasse ? " (dépassé)" : "") : "Aucun découvert autorisé")
                    + ". Régularisez (dépôt, vente de titres) : passé le délai fixé par la banque, le compte peut être fermé.");
            alerteTexte.setForeground(Theme.texte());
        }
        if (alerteDebiteur.isVisible() != debiteur) {
            alerteDebiteur.setVisible(debiteur);
            revalidate();
        }
    }

    /** Onglet affiché : tableau, marche, ordres, composantes, messages ou compte. */
    String onglet() {
        return ONGLETS[onglets.choix()];
    }

    void ouvrirOnglet(String nom) {
        for (int i = 0; i < ONGLETS.length; i++) {
            if (ONGLETS[i].equals(nom)) {
                onglets.setChoix(i);
            }
        }
        majEntete();
    }

    /** Titre et actions de l'en-tête commun, selon l'onglet. */
    void majEntete() {
        String qui = (titulaire.isEmpty() ? nomBanque : titulaire + " · " + nomBanque)
                + (dernierEtat != null && dernierEtat.date() != null ? " · " + dernierEtat.date().libelle() : "");
        switch (onglet()) {
            case "marche" -> ecran.entete("Marché", qui + "  —  cliquez sur un titre pour préparer l'ordre",
                    onglets, direct, deconnexion);
            case "ordres" -> {
                int n = dernierEtat == null ? 0 : dernierEtat.ordres().size();
                int t = dernierEtat == null ? 0 : dernierEtat.engagements().size();
                ecran.entete("Ordres", qui + "  —  " + (n == 0 ? "aucun ordre en attente" : n + " ordre(s) en attente")
                        + (t == 0 ? "" : " · " + t + " engagement(s) à terme") + " · mouvements du compte",
                        onglets, direct, deconnexion);
            }
            case "composantes" -> ecran.entete("Composantes", qui + "  —  vos lignes face aux interventions des gros porteurs",
                    onglets, direct, deconnexion);
            case "messages" -> ecran.entete("Messagerie", qui + "  —  " + (nonLus <= 0 ? "aucun message non lu"
                    : nonLus + " message(s) non lu(s)"), onglets, direct, deconnexion);
            case "compte" -> ecran.entete("Mon compte", qui + "  —  virements, gestion différenciée, consultation, clôture",
                    onglets, direct, deconnexion);
            default -> ecran.entete("Tableau de bord", qui + "  —  vue d'ensemble de vos avoirs",
                    onglets, direct, deconnexion);
        }
    }

    // ------------------------------------------------------------------ pages

    private JComponent pageTableauDeBord() {
        JPanel kpis = Ui.transparent(new GridLayout(1, 4, 14, 0));
        kpis.add(kpiTotal);
        kpis.add(kpiLiquidites);
        kpis.add(kpiTitres);
        kpis.add(kpiPlusValue);
        kpiPlusValue.valeur().coloreeSelonSigne();

        Ui.largeurs(tablePositions, 100, 70, 90, 80, 95, 110, 105, 100, 90);
        Surface positions = Surface.avecTitre("Mes positions", "portefeuille", modelePositions.creerDefilement());

        repartition.setLibelleCentre("lignes");
        Surface carteRepartition = Surface.avecTitre("Répartition", "repartition", repartition);
        evolutionVariation.setFont(Theme.chiffres(12.5f));
        Surface carteEvolution = new Surface(new BorderLayout(0, 10));
        carteEvolution.add(Surface.entete("Évolution du patrimoine", "tendance", evolutionVariation), BorderLayout.NORTH);
        carteEvolution.add(evolution, BorderLayout.CENTER);
        JPanel bas = Ui.transparent(new BorderLayout(14, 0));
        carteRepartition.setPreferredSize(new Dimension(380, 0));
        bas.add(carteRepartition, BorderLayout.WEST);
        bas.add(carteEvolution, BorderLayout.CENTER);
        bas.setPreferredSize(new Dimension(0, 270));

        JPanel milieu = Ui.transparent(new BorderLayout(0, 14));
        milieu.add(positions, BorderLayout.CENTER);
        milieu.add(bas, BorderLayout.SOUTH);

        JPanel page = Ui.transparent(new BorderLayout(0, 14));
        page.add(kpis, BorderLayout.NORTH);
        page.add(milieu, BorderLayout.CENTER);
        return page;
    }

    private JComponent pageOrdres() {
        Ui.largeurs(tableAttente, 60, 70, 70, 70, 80, 95, 100, 110, 100);
        tableAttente.getSelectionModel().addListSelectionListener(e -> majAnnulation());
        annulerOrdre.addActionListener(e -> annulerSelection());
        annulerOrdre.setEnabled(false);
        Surface attente = new Surface(new BorderLayout(0, 10));
        attente.add(Surface.entete("Ordres en attente", "sablier", annulerOrdre), BorderLayout.NORTH);
        JPanel contenu = Ui.transparent(new java.awt.CardLayout());
        contenu.add(modeleAttente.creerDefilement(), "liste");
        contenu.add(attenteVide, "vide");
        attente.add(contenu, BorderLayout.CENTER);
        attente.setPreferredSize(new Dimension(0, 200));

        JTable te = modeleEngagements.creerTable();
        Ui.largeurs(te, 45, 55, 65, 70, 85, 65, 100, 90, 105, 125);
        Surface engagements = new Surface(new BorderLayout(0, 10));
        engagements.add(Surface.entete("Engagements à terme", "sablier", engagementsTotal), BorderLayout.NORTH);
        carteEngagements = Ui.transparent(new java.awt.CardLayout());
        carteEngagements.add(modeleEngagements.creerDefilement(), "liste");
        carteEngagements.add(engagementsVide, "vide");
        engagements.add(carteEngagements, BorderLayout.CENTER);
        engagements.setPreferredSize(new Dimension(0, 190));
        ((java.awt.CardLayout) carteEngagements.getLayout()).show(carteEngagements, "vide");

        JPanel haut = Ui.transparent(new BorderLayout(0, 14));
        haut.add(attente, BorderLayout.NORTH);
        haut.add(engagements, BorderLayout.CENTER);

        JTable t = modeleOperations.creerTable();
        Ui.largeurs(t, 150, 560, 140);
        JPanel page = Ui.transparent(new BorderLayout(0, 14));
        page.add(haut, BorderLayout.NORTH);
        page.add(Surface.avecTitre("Toutes les opérations", "historique", modeleOperations.creerDefilement()), BorderLayout.CENTER);
        this.carteAttente = contenu;
        return page;
    }

    private JPanel carteAttente;

    private void majAttente(List<OrdreEnAttente> ordres) {
        modeleAttente.setLignes(ordres);
        ((java.awt.CardLayout) carteAttente.getLayout()).show(carteAttente, ordres.isEmpty() ? "vide" : "liste");
        majAnnulation();
    }

    private void majEngagements(List<EngagementTerme> engagements) {
        if (!Objects.equals(engagements, modeleEngagements.lignes())) {
            modeleEngagements.setLignes(engagements);
        }
        ((java.awt.CardLayout) carteEngagements.getLayout()).show(carteEngagements, engagements.isEmpty() ? "vide" : "liste");
        if (engagements.isEmpty()) {
            engagementsTotal.setText(" ");
        } else {
            double total = engagements.stream().mapToDouble(EngagementTerme::montant).sum();
            engagementsTotal.setText(engagements.size() + " en cours · solde à régler " + (total > 0 ? "+" : "")
                    + Ui.euros(total));
        }
    }

    private void majAnnulation() {
        int n = tableAttente.getSelectedRowCount();
        annulerOrdre.setEnabled(n > 0);
        annulerOrdre.setText(n > 1 ? "Annuler " + n + " ordres" : "Annuler l'ordre");
    }

    // ------------------------------------------------------------------ panneau d'ordres

    private JComponent colonneOrdres() {
        Surface ordre = new Surface(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 12, 0);
        ordre.add(Surface.entete("Passer un ordre", "cible", null), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 8, 0);
        sens.setPreferredSize(new Dimension(200, 40));
        type.setPreferredSize(new Dimension(200, 34));
        ordre.add(sens, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        type.setFont(Theme.police(Font.BOLD, 12f));
        type.setToolTipText("<html>Marché : exécution immédiate. Limite : à ce prix ou mieux. Stop : déclenché quand le cours "
                + "atteint le seuil.<br>À terme : exécution immédiate, règlement en espèces à la fin du mois simulé.</html>");
        ordre.add(type, c);

        JComboBox<String> comboTitres = new JComboBox<>(titres);
        comboTitres.setMaximumRowCount(12);
        comboTitres.addActionListener(e -> {
            majOrdre();
            String code = codeSelectionne();
            if (code != null) {
                marche.selectionner(code);
            }
        });
        JComboBox<String> comboPf = new JComboBox<>(portefeuilles);
        comboPf.addActionListener(e -> majOrdre());
        champ(ordre, c, "Titre", comboTitres);
        champ(ordre, c, "Portefeuille", comboPf);
        champ(ordre, c, "Quantité", quantite);
        quantite.addChangeListener(e -> majOrdre());

        JPanel puces = Ui.ligne(6);
        for (int q : new int[]{1, 10, 50, 100}) {
            JButton b = Ui.puce(String.valueOf(q));
            b.addActionListener(e -> quantite.setValue(q));
            puces.add(b);
        }
        JButton max = Ui.puce("Max");
        max.addActionListener(e -> quantiteMax());
        puces.add(max);
        c.gridy++;
        c.insets = new Insets(-4, -6, 14, 0);
        ordre.add(puces, c);

        prix.putClientProperty("JTextField.leadingIcon", Theme.icone("cible", 16));
        prix.putClientProperty("JTextField.placeholderText", "Prix au centime");
        prix.putClientProperty("FlatLaf.style", "margin: 6,8,6,8");
        prix.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                majOrdre();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                majOrdre();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                majOrdre();
            }
        });
        prix.addActionListener(e -> passerOrdre());
        c.gridy++;
        c.insets = new Insets(0, 0, 5, 0);
        ordre.add(libellePrix, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 14, 0);
        ordre.add(prix, c);
        libellePrix.setVisible(false);
        prix.setVisible(false);

        JPanel recap = new JPanel(new GridLayout(3, 2, 0, 6)) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.alpha(Theme.texte(), Theme.sombre() ? 10 : 8));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g.dispose();
            }
        };
        recap.setOpaque(false);
        recap.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        for (JLabel l : new JLabel[]{recapCours, recapMontant, recapDispo}) {
            l.setFont(Theme.chiffres(13f));
            l.setHorizontalAlignment(JLabel.RIGHT);
        }
        recap.add(Ui.discret("Cours actuel", 12.5f));
        recap.add(recapCours);
        recap.add(Ui.discret("Montant estimé", 12.5f));
        recap.add(recapMontant);
        recap.add(recapDispoLibelle);
        recap.add(recapDispo);
        c.gridy++;
        c.insets = new Insets(0, 0, 14, 0);
        ordre.add(recap, c);

        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        ordre.add(envoyer, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        noteOrdre.setHorizontalAlignment(JLabel.CENTER);
        ordre.add(noteOrdre, c);

        envoyer.addActionListener(e -> passerOrdre());
        sens.surChangement(i -> {
            Color couleur = i == 0 ? Theme.boutonHausse() : Theme.boutonBaisse();
            JButton modele = Ui.boutonPrincipal("", null, couleur);
            envoyer.putClientProperty("FlatLaf.style", modele.getClientProperty("FlatLaf.style"));
            majOrdre();
        });
        type.surChangement(i -> {
            boolean conditionnel = i == 1 || i == 2;
            libellePrix.setText(i == 2 ? "Seuil de déclenchement (€)" : "Prix limite (€)");
            libellePrix.setVisible(conditionnel);
            prix.setVisible(conditionnel);
            if (conditionnel && prix.getText().isBlank()) {
                String code = codeSelectionne();
                InfoTitre t = code == null ? null : historique.info(code);
                if (t != null) {
                    prix.setText(String.format(java.util.Locale.FRANCE, "%.2f", t.cours()));
                }
            }
            ordre.revalidate();
            majOrdre();
            if (conditionnel) {
                prix.requestFocusInWindow();
                prix.selectAll();
            }
        });

        Surface gestion = new Surface(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 0;
        g.gridwidth = 2;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 12, 0);
        gestion.add(Surface.entete("Gestion du compte", "banque", null), g);
        montantFonds.putClientProperty("JTextField.placeholderText", "Montant en €");
        montantFonds.putClientProperty("JTextField.leadingIcon", Theme.icone("pieces", 16));
        montantFonds.putClientProperty("FlatLaf.style", "margin: 6,8,6,8");
        g.gridy++;
        g.insets = new Insets(0, 0, 8, 0);
        gestion.add(montantFonds, g);
        JButton depot = Ui.boutonSecondaire("Déposer", "depot");
        JButton retrait = Ui.boutonSecondaire("Retirer", "retrait");
        depot.addActionListener(e -> mouvementFonds(true));
        retrait.addActionListener(e -> mouvementFonds(false));
        montantFonds.addActionListener(e -> mouvementFonds(true));
        g.gridy++;
        g.gridwidth = 1;
        g.insets = new Insets(0, 0, 14, 4);
        gestion.add(depot, g);
        g.gridx = 1;
        g.insets = new Insets(0, 4, 14, 0);
        gestion.add(retrait, g);
        nomPortefeuille.putClientProperty("JTextField.placeholderText", "Nouveau portefeuille");
        nomPortefeuille.putClientProperty("JTextField.leadingIcon", Theme.icone("portefeuille", 16));
        nomPortefeuille.putClientProperty("FlatLaf.style", "margin: 6,8,6,8");
        nomPortefeuille.addActionListener(e -> creerPortefeuille());
        JButton creer = Ui.boutonIcone("plus", "Créer le portefeuille");
        creer.addActionListener(e -> creerPortefeuille());
        JPanel lignePf = Ui.transparent(new BorderLayout(6, 0));
        lignePf.add(nomPortefeuille, BorderLayout.CENTER);
        lignePf.add(creer, BorderLayout.EAST);
        g.gridx = 0;
        g.gridy++;
        g.gridwidth = 2;
        g.insets = new Insets(0, 0, 0, 0);
        gestion.add(lignePf, g);

        JPanel colonne = Ui.transparent(new BorderLayout(0, 14));
        colonne.add(ordre, BorderLayout.NORTH);
        colonne.add(gestion, BorderLayout.CENTER);
        JPanel conteneur = Ui.transparent(new BorderLayout());
        conteneur.add(colonne, BorderLayout.NORTH);
        conteneur.setPreferredSize(new Dimension(320, 0));
        return conteneur;
    }

    private static void champ(JPanel p, GridBagConstraints c, String libelle, JComponent composant) {
        c.gridy++;
        c.insets = new Insets(0, 0, 5, 0);
        p.add(Ui.discret(libelle, 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        p.add(composant, c);
    }

    // ------------------------------------------------------------------ mises à jour

    /** Abonnement au suivi temps réel du compte, chargement initial des courbes. */
    void demarrer(String nouveauClient) {
        observateur = new ObservateurCompte() {
            @Override
            public void compteMisAJour(EtatCompte etat) {
                SwingUtilities.invokeLater(() -> appliquerEtat(etat));
            }

            @Override
            public void messageRecu(MessageClient m) {
                SwingUtilities.invokeLater(() -> messageArrive(m));
            }
        };
        pageCompte.demarrer(nomBanque);
        Ui.enFond(this, () -> {
            souche = Reseau.exporter((ObservateurCompte) observateur);
            banque.abonner(jeton, souche);
            return new Object[]{banque.historiques(), banque.consulterCompte(jeton), banque.evolution(jeton)};
        }, r -> {
            @SuppressWarnings("unchecked")
            Map<String, double[]> h = (Map<String, double[]>) r[0];
            historique.charger(h);
            EtatCompte etat = (EtatCompte) r[1];
            appliquerEtat(etat);
            appliquerEvolution((Evolution) r[2]);
            direct.setEtat("Temps réel", Theme::hausse, true);
            rafraichirCours();
            rafraichirOperations();
            rafraichissement.start();
            titulaire = etat.titulaire();
            majEntete();
            if (nouveauClient != null) {
                Toast.succes(this, "Compte ouvert chez " + nomBanque, "Bienvenue " + titulaire + " : 10 000 € fictifs ont été crédités.");
            } else {
                Toast.succes(this, "Bienvenue " + titulaire, "Votre compte est synchronisé en temps réel.");
            }
        }, this::echec);
    }

    /** Erreur d'un appel : retour au formulaire si la session a expiré, sinon notification. */
    void echec(Throwable ex) {
        if (ex instanceof SessionExpiree) {
            ecran.sessionExpiree(ex.getMessage());
        } else {
            Ui.erreur(this, ex);
        }
    }

    /** Erreur d'un rafraîchissement périodique : seule l'expiration de session est signalée. */
    void echecDiscret(Throwable ex) {
        if (ex instanceof SessionExpiree) {
            ecran.sessionExpiree(ex.getMessage());
        }
        // autres erreurs : le prochain rafraîchissement réessaiera ; la pastille d'état suit les cours
    }

    BanqueService banque() {
        return banque;
    }

    String jeton() {
        return jeton;
    }

    /** Après une opération qui modifie le compte : état et historique relus. */
    void operationFaite() {
        rafraichirCompte();
        rafraichirOperations();
    }

    /** Le client a clôturé son compte : la session est close, retour à l'accueil. */
    void compteCloture(double solde) {
        ecran.compteCloture("Votre compte chez " + nomBanque + " est clôturé"
                + (solde > 0 ? " : " + Ui.euros(solde) + " vous ont été restitués." : "."));
    }

    /** Message poussé par la banque : notification, et messagerie rechargée si elle est affichée. */
    private void messageArrive(MessageClient m) {
        NatureMessage n = m.nature();
        if (n == NatureMessage.ALERTE_DECOUVERT || n == NatureMessage.CLOTURE) {
            Toast.erreur(this, m.titre(), m.texte());
        } else if (n == NatureMessage.VIREMENT_RECU) {
            Toast.succes(this, m.titre(), m.texte());
        } else {
            Toast.info(this, m.titre(), m.texte());
        }
        if (onglet().equals("messages")) {
            pageMessages.charger();
        }
        if (n == NatureMessage.VIREMENT_RECU || n == NatureMessage.REGLEMENT_TERME || n == NatureMessage.VIREMENT_AUTOMATIQUE) {
            rafraichirOperations();
        }
    }

    private void rafraichirEvolution() {
        Ui.enFond(this, () -> banque.evolution(jeton), this::appliquerEvolution, this::echec);
    }

    private void appliquerEvolution(Evolution e) {
        evolution.setEvolution(e);
        double d = evolution.variation();
        if (Double.isNaN(d)) {
            evolutionVariation.setText(" ");
        } else {
            double depart = e.valeurs()[0];
            evolutionVariation.setText((d >= 0 ? "▲ +" : "▼ ") + Ui.euros(d)
                    + (depart > 0 ? "  (" + Ui.pourcent(d / depart * 100) + ")" : ""));
            evolutionVariation.setForeground(Theme.couleur(d));
        }
    }

    private void appliquerEtat(EtatCompte e) {
        String jourAvant = dernierEtat == null || dernierEtat.date() == null ? null : dernierEtat.date().libelle();
        dernierEtat = e;
        suivreOrdres(e.ordres());
        majEngagements(e.engagements() == null ? List.of() : e.engagements());
        majAlerte(e);
        pageCompte.majEtat(e);
        if (e.messagesNonLus() != nonLus) {
            boolean plus = nonLus >= 0 && e.messagesNonLus() > nonLus;
            nonLus = e.messagesNonLus();
            onglets.setPastille(ONGLET_MESSAGES, nonLus);
            if (plus && onglet().equals("messages")) {
                pageMessages.charger();
            }
            majEntete();
        } else if (e.date() != null && !e.date().libelle().equals(jourAvant)) {
            majEntete();
        }
        if (Double.isNaN(valeurOuverture)) {
            valeurOuverture = e.valeurTotale();
        }
        double total = e.valeurTotale();
        kpiTotal.setValeur(total);
        double depuis = total - valeurOuverture;
        kpiTotal.setDetail((depuis >= 0 ? "▲ +" : "▼ ") + Ui.euros(depuis) + " depuis la connexion", Theme.couleur(depuis));
        kpiLiquidites.setValeur(e.liquidites());
        if (e.liquidites() < 0) {
            kpiLiquidites.setDetail("Débiteur · autorisé " + Ui.eurosCompact(e.decouvertAutorise()), Theme.baisse());
        } else {
            kpiLiquidites.setDetail(String.format(java.util.Locale.FRANCE, "%.0f %% du patrimoine",
                    total == 0 ? 0 : e.liquidites() / total * 100)
                    + (e.decouvertAutorise() > 0 ? " · découvert " + Ui.eurosCompact(e.decouvertAutorise()) : ""), null);
        }
        kpiTitres.setValeur(e.valeurTitres());
        long lignes = e.portefeuilles().stream().mapToLong(p -> p.positions().size()).sum();
        kpiTitres.setDetail(lignes + " lignes · " + e.portefeuilles().size() + " portefeuille(s)", null);
        double pv = e.portefeuilles().stream().mapToDouble(EtatPortefeuille::plusValue).sum();
        double cout = e.valeurTitres() - pv;
        kpiPlusValue.setValeur(pv);
        kpiPlusValue.setDetail(cout <= 0 ? " " : Ui.pourcent(pv / cout * 100) + " sur le prix de revient", Theme.couleur(pv));

        List<Ligne> liste = new ArrayList<>();
        List<String> noms = new ArrayList<>();
        Map<String, Double> parts = new LinkedHashMap<>();
        for (EtatPortefeuille p : e.portefeuilles()) {
            noms.add(p.nom());
            for (PositionInfo pos : p.positions()) {
                liste.add(new Ligne(p.nom(), pos));
                parts.merge(pos.code(), pos.valeur(), Double::sum);
            }
        }
        modelePositions.setLignes(liste);
        if (e.liquidites() > 0) {
            parts.put("Liquidités", e.liquidites());
        }
        repartition.setValeurs(parts);

        List<String> actuels = new ArrayList<>();
        for (int i = 0; i < portefeuilles.getSize(); i++) {
            actuels.add(portefeuilles.getElementAt(i));
        }
        if (!actuels.equals(noms)) {
            Object choisi = portefeuilles.getSelectedItem();
            portefeuilles.removeAllElements();
            noms.forEach(portefeuilles::addElement);
            portefeuilles.setSelectedItem(noms.contains(choisi) ? choisi : noms.get(0));
        }
        majOrdre();
    }

    /**
     * Compare les ordres en attente à ceux de l'état précédent : un ordre disparu sans que
     * l'on l'ait annulé ici a été exécuté (ou annulé par la banque) ; l'historique dit lequel.
     */
    private void suivreOrdres(List<OrdreEnAttente> ordres) {
        Set<Long> ids = new HashSet<>();
        ordres.forEach(o -> ids.add(o.id()));
        if (ordresConnus != null) {
            Set<Long> disparus = new HashSet<>(ordresConnus);
            disparus.removeAll(ids);
            disparus.removeIf(annulesIci::remove);
            if (!disparus.isEmpty()) {
                rafraichirOperations(disparus);
            }
        }
        ordresConnus = ids;
        majAttente(ordres);
        if (onglet().equals("ordres")) {
            majEntete();
        }
    }

    void rafraichirCompte() {
        Ui.enFond(this, () -> banque.consulterCompte(jeton), this::appliquerEtat, this::echec);
    }

    private void rafraichirOperations() {
        rafraichirOperations(Set.of());
    }

    /** Recharge l'historique ; annonce le sort des ordres conditionnels {@code disparus}. */
    private void rafraichirOperations(Set<Long> disparus) {
        Ui.enFond(this, () -> banque.historique(jeton), ops -> {
            List<Operation> recentesDabord = new ArrayList<>(ops);
            Collections.reverse(recentesDabord);
            modeleOperations.setLignes(recentesDabord);
            for (long id : disparus) {
                annoncer(id, recentesDabord);
            }
        }, this::echec);
    }

    private void annoncer(long id, List<Operation> recentesDabord) {
        for (Operation op : recentesDabord) {
            String l = op.libelle();
            if (l.contains(" #" + id + "]")) {
                Toast.succes(this, "Ordre #" + id + " exécuté", l.substring(l.indexOf(']') + 1).trim()
                        + " · " + (op.montant() >= 0 ? "+" : "") + Ui.euros(op.montant()));
                return;
            }
            if (l.startsWith("Ordre #" + id + " annulé")) {
                Toast.erreur(this, "Ordre #" + id + " annulé par la banque", l.substring(l.indexOf(':') + 1).trim());
                return;
            }
        }
    }

    private void rafraichirCours() {
        if (coursEnCours) {
            return;
        }
        coursEnCours = true;
        Ui.enFond(this, () -> {
            try {
                return banque.cours();
            } finally {
                coursEnCours = false;
            }
        }, liste -> {
            historique.ajouter(liste);
            marche.mettreAJour(liste);
            tablePositions.repaint();
            if (titres.getSize() == 0) {
                liste.forEach(t -> titres.addElement(t.code() + " — " + t.libelle()));
            }
            majOrdre();
        }, ex -> direct.setEtat("Hors ligne", Theme::baisse, false));
        tableAttente.repaint();
    }

    private String codeSelectionne() {
        Object item = titres.getSelectedItem();
        return item == null ? null : item.toString().split(" ")[0];
    }

    private void selectionnerTitre(String code) {
        for (int i = 0; i < titres.getSize(); i++) {
            if (titres.getElementAt(i).startsWith(code + " ")) {
                if (!Objects.equals(titres.getSelectedItem(), titres.getElementAt(i))) {
                    titres.setSelectedItem(titres.getElementAt(i));
                }
                return;
            }
        }
    }

    private long quantiteDetenue(String portefeuille, String code) {
        if (dernierEtat == null) {
            return 0;
        }
        return dernierEtat.portefeuilles().stream().filter(p -> p.nom().equals(portefeuille))
                .flatMap(p -> p.positions().stream()).filter(p -> p.code().equals(code))
                .mapToLong(PositionInfo::quantite).sum();
    }

    /** Met à jour le récapitulatif et le libellé du bouton d'envoi. */
    private void majOrdre() {
        String code = codeSelectionne();
        InfoTitre t = code == null ? null : historique.info(code);
        long q = ((Number) quantite.getValue()).longValue();
        boolean achat = sens.choix() == 0;
        int genre = type.choix();
        String quoi = Ui.entier(q) + (code != null ? " " + code : "");
        envoyer.setText(switch (genre) {
            case 1 -> (achat ? "Placer : achat limite " : "Placer : vente limite ") + quoi;
            case 2 -> (achat ? "Placer : achat stop " : "Placer : stop-loss ") + quoi;
            case 3 -> (achat ? "Acheter à terme " : "Vendre à terme ") + quoi;
            default -> (achat ? "Acheter " : "Vendre ") + quoi;
        });
        noteOrdre.setText(switch (genre) {
            case 1 -> achat ? "Exécuté dès que le prix tombe à la limite ou moins" : "Exécuté dès que le prix atteint la limite ou plus";
            case 2 -> achat ? "Achat déclenché si le cours monte jusqu'au seuil" : "Vente déclenchée si le cours baisse jusqu'au seuil";
            case 3 -> "Exécuté maintenant, réglé fin " + (dernierEtat != null && dernierEtat.date() != null
                    ? dernierEtat.date().mois() : "de mois") + " (frais compris)";
            default -> "Hors frais de courtage de la banque";
        });
        if (t == null) {
            return;
        }
        double unitaire = t.cours();
        double saisi = prixSaisi();
        if ((genre == 1 || genre == 2) && saisi > 0) {
            unitaire = saisi;
        }
        recapCours.setText(Ui.euros(t.cours()));
        recapMontant.setText(Ui.euros(unitaire * q));
        if (achat) {
            boolean decouvert = dernierEtat != null && dernierEtat.decouvertAutorise() > 0;
            recapDispoLibelle.setText(decouvert ? "Disponible" : "Liquidités disponibles");
            recapDispoLibelle.setToolTipText(decouvert ? "Liquidités + découvert autorisé − achats à terme à régler" : null);
            recapDispo.setText(dernierEtat == null ? "—" : Ui.euros(dernierEtat.disponible()));
            recapDispo.setForeground(dernierEtat != null && unitaire * q > dernierEtat.disponible() ? Theme.baisse() : Theme.texte());
        } else {
            long detenu = quantiteDetenue((String) portefeuilles.getSelectedItem(), t.code());
            recapDispoLibelle.setText("Détenu dans ce portefeuille");
            recapDispo.setText(Ui.entier(detenu) + " titres");
            recapDispo.setForeground(q > detenu ? Theme.baisse() : Theme.texte());
        }
    }

    /** Prix saisi pour un ordre limite ou stop ; NaN s'il est vide ou invalide. */
    private double prixSaisi() {
        try {
            return Double.parseDouble(prix.getText().replace(" ", "").replace("\u202f", "").replace("€", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private void quantiteMax() {
        String code = codeSelectionne();
        InfoTitre t = code == null ? null : historique.info(code);
        if (t == null || dernierEtat == null) {
            return;
        }
        long q;
        if (sens.choix() == 0) {
            boolean conditionnel = type.choix() == 1 || type.choix() == 2;
            double unitaire = conditionnel && prixSaisi() > 0 ? prixSaisi() : t.cours();
            q = (long) (Math.max(0, dernierEtat.disponible()) * 0.99 / unitaire); // marge pour les frais
        } else {
            q = quantiteDetenue((String) portefeuilles.getSelectedItem(), t.code());
        }
        quantite.setValue((int) Math.max(1, Math.min(Integer.MAX_VALUE, q)));
    }

    // ------------------------------------------------------------------ actions

    private void passerOrdre() {
        String pf = (String) portefeuilles.getSelectedItem();
        String code = codeSelectionne();
        long q = ((Number) quantite.getValue()).longValue();
        if (code == null) {
            return;
        }
        boolean achat = sens.choix() == 0;
        if (type.choix() == 3) {
            ordreATerme(pf, code, achat ? Sens.ACHAT : Sens.VENTE, q);
            return;
        }
        if (type.choix() > 0) {
            placerConditionnel(pf, code, achat ? Sens.ACHAT : Sens.VENTE, q, type.choix() == 1 ? TypeOrdre.LIMITE : TypeOrdre.STOP);
            return;
        }
        envoyer.setEnabled(false);
        Ui.enFond(this, () -> achat ? banque.acheter(jeton, pf, code, q) : banque.vendre(jeton, pf, code, q),
                exec -> {
                    envoyer.setEnabled(true);
                    ordreExecute(exec);
                }, ex -> {
                    envoyer.setEnabled(true);
                    echec(ex);
                });
    }

    private void ordreATerme(String pf, String code, Sens s, long q) {
        envoyer.setEnabled(false);
        Ui.enFond(this, () -> banque.ordreATerme(jeton, pf, code, s, q), e -> {
            envoyer.setEnabled(true);
            Toast.succes(this, "Ordre à terme #" + e.id() + " exécuté", e.description()
                    + " · " + (e.montant() >= 0 ? "+" : "") + Ui.euros(e.montant()));
            operationFaite();
        }, ex -> {
            envoyer.setEnabled(true);
            echec(ex);
        });
    }

    private void placerConditionnel(String pf, String code, Sens s, long q, TypeOrdre t) {
        double p = prixSaisi();
        if (!(p > 0)) {
            Toast.erreur(this, "Prix manquant", t == TypeOrdre.LIMITE ? "Indiquez le prix limite." : "Indiquez le seuil de déclenchement.");
            prix.requestFocusInWindow();
            return;
        }
        envoyer.setEnabled(false);
        Ui.enFond(this, () -> banque.placerOrdre(jeton, pf, code, s, q, t, p), o -> {
            envoyer.setEnabled(true);
            Toast.info(this, "Ordre #" + o.id() + " en attente", o.description() + ". Suivi dans l'onglet Ordres.");
            rafraichirCompte();
        }, ex -> {
            envoyer.setEnabled(true);
            echec(ex);
        });
    }

    private void annulerSelection() {
        List<Long> ids = new ArrayList<>();
        for (int l : tableAttente.getSelectedRows()) {
            ids.add(modeleAttente.ligne(tableAttente.convertRowIndexToModel(l)).id());
        }
        if (ids.isEmpty()) {
            return;
        }
        annulesIci.addAll(ids);
        annulerOrdre.setEnabled(false);
        Ui.enFond(this, () -> {
            for (long id : ids) {
                banque.annulerOrdre(jeton, id);
            }
            return null;
        }, r -> {
            Toast.info(this, ids.size() == 1 ? "Ordre #" + ids.get(0) + " annulé" : ids.size() + " ordres annulés",
                    "Aucun frais n'est prélevé pour un ordre annulé.");
            rafraichirCompte();
            rafraichirOperations();
        }, ex -> {
            annulesIci.removeAll(ids);
            rafraichirCompte();
            echec(ex);
        });
    }

    private void ordreExecute(ExecutionOrdre e) {
        boolean achat = e.sens() == Sens.ACHAT;
        Toast.succes(this, (achat ? "Achat" : "Vente") + " exécuté : " + Ui.entier(e.quantite()) + " " + e.code(),
                "à " + Ui.euros(e.prixUnitaire()) + " · frais " + Ui.euros(e.frais()) + " · net " + Ui.euros(e.montantNet()));
        rafraichirCompte();
        rafraichirOperations();
    }

    private void creerPortefeuille() {
        String nom = nomPortefeuille.getText().trim();
        if (nom.isEmpty()) {
            nomPortefeuille.requestFocusInWindow();
            return;
        }
        Ui.enFond(this, () -> {
            banque.creerPortefeuille(jeton, nom);
            return null;
        }, r -> {
            nomPortefeuille.setText("");
            Toast.info(this, "Portefeuille créé", "« " + nom + " » est prêt à recevoir des titres.");
            rafraichirCompte();
        }, this::echec);
    }

    private void mouvementFonds(boolean depot) {
        String saisie = montantFonds.getText();
        if (saisie.isBlank()) {
            montantFonds.requestFocusInWindow();
            return;
        }
        double montant;
        try {
            montant = Double.parseDouble(saisie.replace(" ", "").replace(" ", "").replace("€", "").replace(',', '.'));
        } catch (NumberFormatException ex) {
            Toast.erreur(this, "Montant invalide", saisie);
            return;
        }
        Ui.enFond(this, () -> {
            if (depot) {
                banque.deposer(jeton, montant);
            } else {
                banque.retirer(jeton, montant);
            }
            return null;
        }, r -> {
            montantFonds.setText("");
            Toast.succes(this, depot ? "Dépôt effectué" : "Retrait effectué", Ui.euros(montant));
            rafraichirCompte();
            rafraichirOperations();
        }, this::echec);
    }

    /** Fin de session : désabonnement et déconnexion côté banque. */
    void fermer() {
        rafraichissement.stop();
        new Thread(() -> {
            try {
                if (souche != null) {
                    banque.desabonner(jeton, souche);
                }
                banque.deconnecter(jeton);
            } catch (Exception ignored) {
                // serveur déjà arrêté
            }
            try {
                if (observateur != null) {
                    UnicastRemoteObject.unexportObject(observateur, true);
                }
            } catch (NoSuchObjectException ignored) {
                // pas encore exporté
            }
        }).start();
    }
}
