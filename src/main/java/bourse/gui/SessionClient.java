package bourse.gui;

import bourse.reseau.Reseau;
import bourse.commun.BanqueService;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCompte;
import bourse.commun.Operation;
import bourse.commun.PositionInfo;
import bourse.commun.Sens;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
 * réel (rappel RMI), marché, historique (onglets de l'en-tête), et panneau d'ordres
 * toujours visible. Les opérations sur le compte se font sur place, sans fenêtre.
 */
final class SessionClient extends JPanel {

    private static final String[] ONGLETS = {"tableau", "marche", "historique"};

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
    private final ModeleTable<Operation> modeleRecentes = new ModeleTable<>(null,
            col("Opération", TEXTE, Operation::libelle),
            col("Montant", SIGNE_EUROS, Operation::montant));

    private final PanneauMarche marche = new PanneauMarche(historique);
    private final Pages pages = new Pages();
    private final Segmente onglets = new Segmente(new String[]{"Tableau de bord", "Marché", "Historique"},
            Theme::accent, Theme::accent, Theme::accent);
    private final PastilleStatut direct = new PastilleStatut();
    private final JButton deconnexion = Ui.boutonSecondaire("Se déconnecter", "sortie");

    // Ordres
    private final Segmente sens = new Segmente(new String[]{"Acheter", "Vendre"}, Theme::boutonHausse, Theme::boutonBaisse);
    private final DefaultComboBoxModel<String> portefeuilles = new DefaultComboBoxModel<>();
    private final DefaultComboBoxModel<String> titres = new DefaultComboBoxModel<>();
    private final JSpinner quantite = Ui.spinner(10, 1, 100_000_000, 1);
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
        pages.ajouter("historique", pageHistorique());
        add(pages, BorderLayout.CENTER);
        add(colonneOrdres(), BorderLayout.EAST);

        onglets.surChangement(i -> {
            pages.afficher(ONGLETS[i]);
            if (i == 2) {
                rafraichirOperations();
            }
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
        rafraichissement = new Timer(1000, e -> rafraichirCours());
    }

    /** Onglet affiché : tableau, marche ou historique. */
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
        String qui = titulaire.isEmpty() ? nomBanque : titulaire + " · " + nomBanque;
        switch (onglet()) {
            case "marche" -> ecran.entete("Marché", qui + "  —  cliquez sur un titre pour préparer l'ordre",
                    onglets, direct, deconnexion);
            case "historique" -> ecran.entete("Historique", qui + "  —  mouvements du compte, du plus récent au plus ancien",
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
        JTable recentes = modeleRecentes.creerTable();
        Ui.largeurs(recentes, 300, 110);
        Surface carteRecentes = Surface.avecTitre("Activité récente", "historique", modeleRecentes.creerDefilement());
        JPanel bas = Ui.transparent(new GridLayout(1, 2, 14, 0));
        bas.add(carteRepartition);
        bas.add(carteRecentes);
        bas.setPreferredSize(new Dimension(0, 270));

        JPanel milieu = Ui.transparent(new BorderLayout(0, 14));
        milieu.add(positions, BorderLayout.CENTER);
        milieu.add(bas, BorderLayout.SOUTH);

        JPanel page = Ui.transparent(new BorderLayout(0, 14));
        page.add(kpis, BorderLayout.NORTH);
        page.add(milieu, BorderLayout.CENTER);
        return page;
    }

    private JComponent pageHistorique() {
        JTable t = modeleOperations.creerTable();
        Ui.largeurs(t, 150, 560, 140);
        return Surface.avecTitre("Toutes les opérations", "historique", modeleOperations.creerDefilement());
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
        ordre.add(sens, c);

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
        JLabel note = Ui.discret("Hors frais de courtage de la banque", 11.5f);
        note.setHorizontalAlignment(JLabel.CENTER);
        ordre.add(note, c);

        envoyer.addActionListener(e -> passerOrdre());
        sens.surChangement(i -> {
            Color couleur = i == 0 ? Theme.boutonHausse() : Theme.boutonBaisse();
            JButton modele = Ui.boutonPrincipal("", null, couleur);
            envoyer.putClientProperty("FlatLaf.style", modele.getClientProperty("FlatLaf.style"));
            majOrdre();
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
        };
        Ui.enFond(this, () -> {
            souche = Reseau.exporter((ObservateurCompte) observateur);
            banque.abonner(jeton, souche);
            return new Object[]{banque.historiques(), banque.consulterCompte(jeton)};
        }, r -> {
            @SuppressWarnings("unchecked")
            Map<String, double[]> h = (Map<String, double[]>) r[0];
            historique.charger(h);
            EtatCompte etat = (EtatCompte) r[1];
            appliquerEtat(etat);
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
        });
    }

    private void appliquerEtat(EtatCompte e) {
        dernierEtat = e;
        if (Double.isNaN(valeurOuverture)) {
            valeurOuverture = e.valeurTotale();
        }
        double total = e.valeurTotale();
        kpiTotal.setValeur(total);
        double depuis = total - valeurOuverture;
        kpiTotal.setDetail((depuis >= 0 ? "▲ +" : "▼ ") + Ui.euros(depuis) + " depuis la connexion", Theme.couleur(depuis));
        kpiLiquidites.setValeur(e.liquidites());
        kpiLiquidites.setDetail(String.format(java.util.Locale.FRANCE, "%.0f %% du patrimoine",
                total == 0 ? 0 : e.liquidites() / total * 100), null);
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

    private void rafraichirCompte() {
        Ui.enFond(this, () -> banque.consulterCompte(jeton), this::appliquerEtat);
    }

    private void rafraichirOperations() {
        Ui.enFond(this, () -> banque.historique(jeton), ops -> {
            List<Operation> recentesDabord = new ArrayList<>(ops);
            Collections.reverse(recentesDabord);
            modeleOperations.setLignes(recentesDabord);
            modeleRecentes.setLignes(recentesDabord.subList(0, Math.min(8, recentesDabord.size())));
        });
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
        envoyer.setText((achat ? "Acheter " : "Vendre ") + Ui.entier(q) + (code != null ? " " + code : ""));
        if (t == null) {
            return;
        }
        recapCours.setText(Ui.euros(t.cours()));
        recapMontant.setText(Ui.euros(t.cours() * q));
        if (achat) {
            recapDispoLibelle.setText("Liquidités disponibles");
            recapDispo.setText(dernierEtat == null ? "—" : Ui.euros(dernierEtat.liquidites()));
            recapDispo.setForeground(dernierEtat != null && t.cours() * q > dernierEtat.liquidites() ? Theme.baisse() : Theme.texte());
        } else {
            long detenu = quantiteDetenue((String) portefeuilles.getSelectedItem(), t.code());
            recapDispoLibelle.setText("Détenu dans ce portefeuille");
            recapDispo.setText(Ui.entier(detenu) + " titres");
            recapDispo.setForeground(q > detenu ? Theme.baisse() : Theme.texte());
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
            q = (long) (dernierEtat.liquidites() * 0.99 / t.cours()); // marge pour les frais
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
        envoyer.setEnabled(false);
        Ui.enFond(this, () -> achat ? banque.acheter(jeton, pf, code, q) : banque.vendre(jeton, pf, code, q),
                exec -> {
                    envoyer.setEnabled(true);
                    ordreExecute(exec);
                }, ex -> {
                    envoyer.setEnabled(true);
                    Ui.erreur(this, ex);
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
        });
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
        });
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
