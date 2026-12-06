package bourse.gui;

import bourse.client.Affichage;
import bourse.reseau.Reseau;
import bourse.commun.BourseService;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCours;
import bourse.commun.PositionInfo;
import bourse.commun.Sens;
import bourse.commun.InfoStrategie;
import bourse.porteur.GrosPorteur;
import bourse.porteur.strategie.Strategies;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.rmi.NoSuchObjectException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static bourse.gui.ModeleTable.Format.BADGE;
import static bourse.gui.ModeleTable.Format.CODE;
import static bourse.gui.ModeleTable.Format.ENTIER;
import static bourse.gui.ModeleTable.Format.EUROS;
import static bourse.gui.ModeleTable.col;
import static bourse.gui.ModeleTable.flash;

/**
 * Poste d'un gros porteur, affiché dans l'écran « Gros porteur » : accès direct au
 * marché, ordres massifs manuels ou stratégie automatique (cycle classique
 * d'accumulation / distribution, ou une stratégie du registre {@link Strategies}) qui
 * fait bouger les cours.
 */
final class PosteGrosPorteur extends JPanel {

    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");

    private record Evenement(String heure, String texte, int genre) {
    }

    private final EcranGrosPorteur ecran;
    private final GrosPorteur porteur;
    private final BourseService bourse;
    private final HistoriqueCours historique = new HistoriqueCours();

    private final CarteKpi kpiLiquidites = new CarteKpi("Liquidités", "pieces", () -> new Color(0x06B6D4), Ui::euros, false);
    private final CarteKpi kpiTitres = new CarteKpi("Exposition en titres", "graphique", () -> new Color(0x8B5CF6), Ui::euros, false);
    private final CarteKpi kpiTotal = new CarteKpi("Valeur totale", "portefeuille", Theme::accent, Ui::euros, true);
    private final CarteKpi kpiResultat = new CarteKpi("Résultat de la séance", "tendance", Theme::hausse,
            v -> (v > 0 ? "+" : "") + Ui.euros(v), false);
    private double valeurInitiale = Double.NaN;

    private final PanneauMarche marche = new PanneauMarche(historique);
    private final ModeleTable<PositionInfo> modelePositions = new ModeleTable<>(PositionInfo::code,
            col("Titre", CODE, PositionInfo::code),
            col("Quantité", ENTIER, PositionInfo::quantite),
            flash("Valeur", EUROS, PositionInfo::valeur),
            col("Perf.", BADGE, PositionInfo::plusValuePourcent));
    private final DefaultListModel<Evenement> journal = new DefaultListModel<>();

    private final DefaultComboBoxModel<String> titres = new DefaultComboBoxModel<>();
    private final JSpinner quantite = Ui.spinner(20_000, 1, 100_000_000, 1_000);
    private final JLabel montant = new JLabel("—");
    private final Interrupteur automatique = new Interrupteur("Stratégie automatique");
    private final PastilleStatut statut = new PastilleStatut();
    private final JButton quitter = Ui.boutonSecondaire("Quitter le marché", "sortie");
    /** Stratégies proposées : le cycle classique (null) puis celles du registre. */
    private static final InfoStrategie CYCLE_CLASSIQUE = new InfoStrategie("Cycle classique",
            "Accumulation progressive d'un titre en tranches, conservation, puis distribution.");
    private final DefaultComboBoxModel<InfoStrategie> strategies = new DefaultComboBoxModel<>();
    private final JComboBox<InfoStrategie> choixStrategie = new JComboBox<>(strategies);
    private final JLabel descriptionStrategie = Ui.paragraphe(" ", 11.5f);
    private final AtomicBoolean strategieActive = new AtomicBoolean();
    private Thread strategie;

    private volatile boolean compteEnCours;
    private volatile ObservateurCours souche;
    private final ObservateurCours observateur = new ObservateurCours() {
        @Override
        public void coursMisAJour(List<InfoTitre> liste) {
            SwingUtilities.invokeLater(() -> appliquerCours(liste));
        }
    };

    PosteGrosPorteur(EcranGrosPorteur ecran, GrosPorteur porteur) {
        super(new BorderLayout(0, 18));
        setOpaque(false);
        this.ecran = ecran;
        this.porteur = porteur;
        this.bourse = porteur.bourse();
        statut.setEtat("Stratégie à l'arrêt", Theme::texteDiscret, false);
        quitter.addActionListener(e -> ecran.quitterMarche());

        JPanel kpis = Ui.transparent(new GridLayout(1, 4, 14, 0));
        kpis.add(kpiTotal);
        kpis.add(kpiLiquidites);
        kpis.add(kpiTitres);
        kpis.add(kpiResultat);
        kpiResultat.valeur().coloreeSelonSigne();

        JTable tablePositions = modelePositions.creerTable();
        Ui.largeurs(tablePositions, 70, 100, 150, 90);
        Surface positions = Surface.avecTitre("Positions", "portefeuille", modelePositions.creerDefilement());
        JList<Evenement> liste = new JList<>(journal);
        liste.setCellRenderer(new RenduEvenement());
        liste.setOpaque(false);
        JScrollPane defil = new JScrollPane(liste);
        defil.setBorder(BorderFactory.createEmptyBorder());
        defil.getViewport().setOpaque(false);
        defil.setOpaque(false);
        Surface carteJournal = Surface.avecTitre("Journal des ordres", "historique", defil);

        JSplitPane droiteBas = new JSplitPane(JSplitPane.VERTICAL_SPLIT, positions, carteJournal);
        droiteBas.setResizeWeight(0.45);
        droiteBas.setBorder(null);
        droiteBas.setOpaque(false);
        JPanel droite = Ui.transparent(new BorderLayout(0, 14));
        droite.add(carteOrdre(), BorderLayout.NORTH);
        droite.add(droiteBas, BorderLayout.CENTER);
        droite.setPreferredSize(new Dimension(470, 0));

        JPanel centre = Ui.transparent(new BorderLayout(18, 0));
        centre.add(marche, BorderLayout.CENTER);
        centre.add(droite, BorderLayout.EAST);

        add(kpis, BorderLayout.NORTH);
        add(centre, BorderLayout.CENTER);

        marche.surSelection(code -> {
            for (int i = 0; i < titres.getSize(); i++) {
                if (titres.getElementAt(i).startsWith(code + " ") && !titres.getElementAt(i).equals(titres.getSelectedItem())) {
                    titres.setSelectedItem(titres.getElementAt(i));
                }
            }
        });
    }

    /** En-tête commun : nom du porteur, statut de la stratégie, sortie. */
    void majEntete() {
        ecran.entete(porteur.getNom(), "Investisseur institutionnel  ·  accès direct au marché", statut, quitter);
    }

    private JComponent carteOrdre() {
        Surface s = new Surface(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 12, 0);
        s.add(Surface.entete("Ordre de bloc", "eclair", null), c);

        JComboBox<String> combo = new JComboBox<>(titres);
        combo.setMaximumRowCount(12);
        combo.addActionListener(e -> {
            Object item = titres.getSelectedItem();
            if (item != null) {
                marche.selectionner(item.toString().split(" ")[0]);
            }
            majMontant();
        });
        quantite.addChangeListener(e -> majMontant());

        c.gridy++;
        c.gridwidth = 1;
        c.insets = new Insets(0, 0, 5, 8);
        s.add(Ui.discret("Titre", 12.5f), c);
        c.gridx = 1;
        c.insets = new Insets(0, 8, 5, 0);
        s.add(Ui.discret("Quantité", 12.5f), c);
        c.gridy++;
        c.gridx = 0;
        c.insets = new Insets(0, 0, 8, 8);
        s.add(combo, c);
        c.gridx = 1;
        c.insets = new Insets(0, 8, 8, 0);
        s.add(quantite, c);

        JPanel puces = Ui.ligne(6);
        for (int q : new int[]{10_000, 50_000, 100_000, 250_000}) {
            JButton b = Ui.puce(Ui.entier(q));
            b.addActionListener(e -> quantite.setValue(q));
            puces.add(b);
        }
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(0, -6, 10, 0);
        s.add(puces, c);

        JPanel ligneMontant = Ui.transparent(new BorderLayout());
        ligneMontant.add(Ui.discret("Montant estimé", 12.5f), BorderLayout.WEST);
        montant.setFont(Theme.chiffres(14f));
        ligneMontant.add(montant, BorderLayout.EAST);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        s.add(ligneMontant, c);

        JButton acheter = Ui.boutonPrincipal("Acheter en masse", "tendance", Theme.boutonHausse());
        JButton vendre = Ui.boutonPrincipal("Vendre en masse", "retrait", Theme.boutonBaisse());
        acheter.addActionListener(e -> ordre(Sens.ACHAT));
        vendre.addActionListener(e -> ordre(Sens.VENTE));
        JPanel boutons = Ui.transparent(new GridLayout(1, 2, 10, 0));
        boutons.add(acheter);
        boutons.add(vendre);
        c.gridy++;
        c.insets = new Insets(0, 0, 14, 0);
        s.add(boutons, c);

        strategies.addElement(CYCLE_CLASSIQUE);
        try {
            Strategies.liste().forEach(strategies::addElement);
        } catch (RuntimeException e) {
            // registre indisponible : seul le cycle classique est proposé
        }
        choixStrategie.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(l, v instanceof InfoStrategie st ? st.nom() : v, i, sel, focus);
            }
        });
        choixStrategie.setToolTipText("Stratégie appliquée quand la stratégie automatique est activée");
        choixStrategie.addActionListener(e -> majDescriptionStrategie());
        majDescriptionStrategie();

        automatique.surChangement(this::basculerStrategie);
        JPanel ligneAuto = Ui.transparent(new BorderLayout(12, 0));
        ligneAuto.add(automatique, BorderLayout.WEST);
        ligneAuto.add(choixStrategie, BorderLayout.CENTER);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        s.add(ligneAuto, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        s.add(descriptionStrategie, c);
        return s;
    }

    private void majDescriptionStrategie() {
        Object choix = strategies.getSelectedItem();
        String d = choix instanceof InfoStrategie st ? st.description() : " ";
        descriptionStrategie.setText(d);
    }

    // ------------------------------------------------------------------ mises à jour

    void demarrer() {
        Ui.enFond(this, () -> {
            souche = Reseau.exporter((ObservateurCours) observateur);
            bourse.abonner(souche);
            return new Object[]{bourse.historiques(), bourse.listerTitres()};
        }, r -> {
            @SuppressWarnings("unchecked")
            Map<String, double[]> h = (Map<String, double[]>) r[0];
            historique.charger(h);
            @SuppressWarnings("unchecked")
            List<InfoTitre> l = (List<InfoTitre>) r[1];
            appliquerCours(l);
            journaliser("Connecté au marché avec un accès direct.");
            Toast.info(this, "Connecté au marché", "Vos ordres déplacent les cours de tous les clients.");
        });
    }

    private void appliquerCours(List<InfoTitre> liste) {
        historique.ajouter(liste);
        marche.mettreAJour(liste);
        if (titres.getSize() == 0) {
            liste.forEach(t -> titres.addElement(t.code() + " — " + t.libelle()));
        }
        majMontant();
        rafraichirCompte();
    }

    private void rafraichirCompte() {
        if (compteEnCours) {
            return;
        }
        compteEnCours = true;
        Ui.enFond(this, () -> {
            try {
                return bourse.compteGrosPorteur(porteur.jeton());
            } finally {
                compteEnCours = false;
            }
        }, this::appliquerCompte, ex -> {
            if (ex instanceof bourse.commun.SessionExpiree) {
                ecran.sessionExpiree(ex.getMessage());
            }
        });
    }

    private void appliquerCompte(EtatCompte e) {
        if (Double.isNaN(valeurInitiale)) {
            valeurInitiale = e.valeurTotale();
        }
        kpiLiquidites.setValeur(e.liquidites());
        kpiLiquidites.setDetail(String.format(java.util.Locale.FRANCE, "%.0f %% du capital disponible",
                e.valeurTotale() == 0 ? 0 : e.liquidites() / e.valeurTotale() * 100), null);
        kpiTitres.setValeur(e.valeurTitres());
        long lignes = e.portefeuilles().stream().mapToLong(p -> p.positions().size()).sum();
        kpiTitres.setDetail(lignes == 0 ? "Aucune position" : lignes + " position(s) ouverte(s)", null);
        kpiTotal.setValeur(e.valeurTotale());
        kpiTotal.setDetail(Ui.eurosCompact(e.valeurTotale()) + " sous gestion", null);
        double r = e.valeurTotale() - valeurInitiale;
        kpiResultat.setValeur(r);
        kpiResultat.setDetail(valeurInitiale == 0 ? " " : Ui.pourcent(r / valeurInitiale * 100) + " depuis l'ouverture", Theme.couleur(r));
        modelePositions.setLignes(e.portefeuilles().stream().flatMap(p -> p.positions().stream()).toList());
    }

    private String codeSelectionne() {
        Object item = titres.getSelectedItem();
        return item == null ? null : item.toString().split(" ")[0];
    }

    private void majMontant() {
        String code = codeSelectionne();
        InfoTitre t = code == null ? null : historique.info(code);
        if (t != null) {
            montant.setText("≈ " + Ui.euros(t.cours() * ((Number) quantite.getValue()).longValue()));
        }
    }

    private void ordre(Sens sens) {
        String code = codeSelectionne();
        if (code == null) {
            return;
        }
        long q = ((Number) quantite.getValue()).longValue();
        Ui.enFond(this, () -> bourse.ordreGrosPorteur(porteur.jeton(), code, sens, q), (ExecutionOrdre e) -> {
            journaliser(Affichage.executionSimple(e));
            Toast.afficher(this, sens == Sens.ACHAT ? Toast.Genre.SUCCES : Toast.Genre.INFO,
                    (sens == Sens.ACHAT ? "Bloc acheté : " : "Bloc vendu : ") + Ui.entier(q) + " " + code,
                    "Impact sur le cours : " + Ui.pourcent(e.impactPourcent()));
        }, ex -> {
            if (ex instanceof bourse.commun.SessionExpiree) {
                ecran.sessionExpiree(ex.getMessage());
            } else {
                Ui.erreur(this, ex);
            }
        });
    }

    private void basculerStrategie(boolean actif) {
        if (actif) {
            strategieActive.set(true);
            statut.setEtat("Stratégie active", Theme::ambre, true);
            ecran.strategie(true);
            if (strategie != null && strategie.isAlive()) {
                return; // le cycle en cours reprend simplement
            }
            InfoStrategie choix = (InfoStrategie) strategies.getSelectedItem();
            bourse.porteur.strategie.Strategie algorithme;
            try {
                algorithme = choix == null || choix == CYCLE_CLASSIQUE ? null : Strategies.creer(choix.nom());
            } catch (IllegalArgumentException e) {
                Toast.erreur(this, "Stratégie indisponible", e.getMessage());
                strategieActive.set(false);
                automatique.setActif(false);
                statut.setEtat("Stratégie à l'arrêt", Theme::texteDiscret, false);
                ecran.strategie(false);
                return;
            }
            choixStrategie.setEnabled(false);
            Thread t = new Thread(() -> {
                try {
                    if (algorithme == null) {
                        porteur.executerStrategie(this::journaliser, strategieActive::get);
                    } else {
                        porteur.executerStrategie(algorithme, this::journaliser, strategieActive::get);
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                    journaliser(">>> Stratégie interrompue : " + e.getMessage());
                }
                SwingUtilities.invokeLater(() -> {
                    choixStrategie.setEnabled(true);
                    if (!strategieActive.get()) {
                        statut.setEtat("Stratégie à l'arrêt", Theme::texteDiscret, false);
                        ecran.strategie(false);
                    } else {
                        // arrêt inattendu (erreur) : l'interrupteur revient à l'arrêt
                        strategieActive.set(false);
                        automatique.setActif(false);
                        statut.setEtat("Stratégie à l'arrêt", Theme::texteDiscret, false);
                        ecran.strategie(false);
                    }
                });
            }, "strategie-" + porteur.getNom());
            t.setDaemon(true);
            t.start();
            strategie = t;
            String nom = choix == null ? CYCLE_CLASSIQUE.nom() : choix.nom();
            statut.setEtat("Stratégie active : " + nom, Theme::ambre, true);
            Toast.info(this, "Stratégie « " + nom + " » activée", choix == null ? "" : choix.description());
        } else {
            strategieActive.set(false);
            statut.setEtat("Arrêt en cours…", Theme::texteDiscret, true);
            journaliser(">>> Arrêt demandé : la position en cours va être soldée.");
        }
    }

    /** Ajoute une ligne au journal, la plus récente en haut (appelable depuis n'importe quel fil). */
    private void journaliser(String message) {
        String heure = LocalTime.now().format(HEURE);
        int genre = message.contains("ACHAT") ? 1 : message.contains("VENTE") ? -1 : message.startsWith(">>>") ? 2 : 0;
        String texte = message.replace(">>> ", "").trim();
        SwingUtilities.invokeLater(() -> {
            journal.add(0, new Evenement(heure, texte, genre));
            if (journal.size() > 300) {
                journal.remove(journal.size() - 1);
            }
        });
    }

    /** Quitte le marché : arrêt de la stratégie et désabonnement. */
    void fermer() {
        strategieActive.set(false);
        new Thread(() -> {
            try {
                if (souche != null) {
                    bourse.desabonner(souche);
                }
            } catch (Exception ignored) {
                // serveur arrêté
            }
            try {
                UnicastRemoteObject.unexportObject(observateur, true);
            } catch (NoSuchObjectException ignored) {
                // pas exporté
            }
        }).start();
    }

    /** Rendu d'une ligne du journal : heure, puce colorée selon le type, texte. */
    private static final class RenduEvenement extends JComponent implements ListCellRenderer<Evenement> {
        private Evenement e;

        @Override
        public Component getListCellRendererComponent(JList<? extends Evenement> l, Evenement valeur, int index,
                                                      boolean selection, boolean focus) {
            e = valeur;
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 30);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            Color c = switch (e.genre()) {
                case 1 -> Theme.hausse();
                case -1 -> Theme.baisse();
                case 2 -> Theme.accent();
                default -> Theme.texteDiscret();
            };
            g.setFont(Theme.police(Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            int base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
            g.setColor(Theme.texteDiscret());
            g.drawString(e.heure(), 2, base);
            int x = 2 + fm.stringWidth("00:00:00") + 10;
            g.setColor(c);
            g.fillOval(x, getHeight() / 2 - 3, 7, 7);
            g.setFont(Theme.police(e.genre() == 2 ? Font.BOLD : Font.PLAIN, 12.5f));
            g.setColor(e.genre() == 0 ? Theme.texteDiscret() : Theme.texte());
            g.drawString(e.texte(), x + 16, base);
            g.dispose();
        }
    }
}
