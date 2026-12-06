package bourse.gui;

import bourse.commun.AdministrationService;
import bourse.commun.DateSimulee;
import bourse.commun.InfoRobot;
import bourse.commun.ParametresGestion;
import bourse.commun.ResumeCompte;
import bourse.commun.SessionExpiree;
import bourse.protocole.EnTete;
import bourse.protocole.Statut;
import bourse.protocole.TraceRequete;
import bourse.reseau.Reseau;
import bourse.serveur.ServeurBourse;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static bourse.gui.ModeleTable.Format.CODE;
import static bourse.gui.ModeleTable.Format.DISCRET;
import static bourse.gui.ModeleTable.Format.ENTIER;
import static bourse.gui.ModeleTable.Format.ETIQUETTE;
import static bourse.gui.ModeleTable.Format.EUROS;
import static bourse.gui.ModeleTable.Format.TEXTE;
import static bourse.gui.ModeleTable.col;

/**
 * Écran « Administration » : connexion par le mot de passe administrateur du serveur, puis
 * la base des comptes de toutes les banques (fermeture des comptes débiteurs depuis N jours),
 * les règles de gestion (N, M, seuil), les gros porteurs automatiques (actifs ou suspendus),
 * le journal des requêtes du protocole et le contenu de l'espace de tuples.
 * Les données de l'onglet affiché sont relues toutes les trois secondes.
 */
final class EcranAdministration extends Ecran {

    private static final String[] ONGLETS = {"comptes", "regles", "porteurs", "journal", "espace"};
    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
    private static final Color TEINTE = new Color(0xE11D48);

    private final CardLayout cartes = new CardLayout();
    private final JPanel corps = Ui.transparent(cartes);

    // Connexion
    private final JPasswordField motDePasse = new JPasswordField();
    private final JButton connecter = Ui.boutonPrincipal("Se connecter", "cadenas", TEINTE);
    private final JLabel indice = Ui.discret(" ", 11.5f);

    // Session
    private AdministrationService admin;
    private String jeton;
    private final Segmente onglets = new Segmente(new String[]{"Comptes", "Règles", "Gros porteurs", "Journal", "Espace"},
            Theme::accent, Theme::accent, Theme::accent, Theme::accent, Theme::accent);
    private final PastilleStatut jour = new PastilleStatut();
    private final JButton deconnexion = Ui.boutonIcone("sortie", "Se déconnecter de l'administration");
    private final Pages pages = new Pages();
    private final Timer rafraichissement = new Timer(3000, e -> rafraichir());
    private final Set<String> enCours = new HashSet<>();

    // Comptes
    private final ModeleTable<ResumeCompte> modeleComptes = new ModeleTable<>(r -> r.banque() + "/" + r.identifiant(),
            col("Banque", DISCRET, ResumeCompte::banque),
            col("Identifiant", CODE, ResumeCompte::identifiant),
            col("Titulaire", TEXTE, ResumeCompte::titulaire),
            col("Liquidités", EUROS, ResumeCompte::liquidites),
            col("Valeur", EUROS, ResumeCompte::valeurTotale),
            col("Découvert", EUROS, ResumeCompte::decouvertAutorise),
            col("Lignes", ENTIER, r -> (long) r.positions()),
            col("Jours débiteur", ENTIER, r -> r.joursDebiteur() < 0 ? null : r.joursDebiteur()),
            col("Inactivité (j)", ENTIER, ResumeCompte::joursInactivite),
            col("État", ETIQUETTE, EcranAdministration::etat));
    private final JTable tableComptes = modeleComptes.creerTable();
    private final JLabel resumeComptes = Ui.discret(" ", 12f);
    private final JCheckBox afficherClos = new JCheckBox("Comptes clos");
    private final JButton fermerNegatifs = Ui.boutonPrincipal("Fermer les comptes négatifs", "croix", Theme.boutonBaisse());
    private final JButton fermerCompte = Ui.boutonSecondaire("Fermer ce compte", "croix");
    private final JLabel detailCompte = Ui.discret(" ", 12f);
    private List<ResumeCompte> comptes = List.of();
    private ParametresGestion parametres;

    // Règles
    private final JSpinner joursDecouvert = Ui.spinner(10, 1, 3650, 1);
    private final JSpinner joursInactivite = Ui.spinner(15, 1, 3650, 1);
    private final JTextField seuilInactivite = Ui.champ("Seuil en €", "pieces");
    private final JButton enregistrerRegles = Ui.boutonPrincipal("Enregistrer les règles", "valide", Theme.accent());
    private final JLabel reglesActuelles = Ui.discret(" ", 12f);

    // Gros porteurs
    private final JPanel listeRobots = new JPanel();
    private final Map<String, RangeeRobot> rangees = new LinkedHashMap<>();
    private final JLabel robotsVide = Ui.discret("Aucun gros porteur automatique sur ce serveur.", 12.5f);
    private final JLabel resumeRobots = Ui.discret(" ", 12f);

    // Journal
    private final ModeleTable<TraceRequete> modeleJournal = new ModeleTable<>(null,
            col("Heure", DISCRET, t -> t.entete() == null ? "" : HEURE.format(Instant.ofEpochMilli(t.entete().horodatage()))),
            col("Banque", TEXTE, TraceRequete::banque),
            col("Requête", CODE, t -> t.entete() == null || t.entete().type() == null ? "" : t.entete().type().name()),
            col("N°", ENTIER, t -> t.entete() == null ? null : t.entete().numero()),
            col("Émetteur", TEXTE, t -> t.entete() == null ? "" : t.entete().emetteur()),
            col("Statut", ETIQUETTE, t -> statut(t.statut())),
            col("Message", DISCRET, TraceRequete::message),
            col("Durée (µs)", ENTIER, TraceRequete::dureeMicros));
    private final JTextField filtreJournal = Ui.champ("Filtrer : banque, requête, émetteur, statut…", "recherche");
    private final Interrupteur journalDirect = new Interrupteur("En direct");
    private final JLabel resumeJournal = Ui.discret(" ", 12f);
    private List<TraceRequete> journal = List.of();

    // Espace de tuples
    private final Donut repartitionEspace = new Donut();
    private record Entree(String classe, int nombre, double part) {
    }
    private final ModeleTable<Entree> modeleEspace = new ModeleTable<>(Entree::classe,
            col("Classe d'entrée", CODE, Entree::classe),
            ModeleTable.flash("Entrées", ENTIER, e -> (long) e.nombre()),
            col("Part", TEXTE, e -> String.format(Locale.FRANCE, "%.1f %%", e.part())));
    private final JLabel resumeEspace = Ui.discret(" ", 12f);

    EcranAdministration() {
        corps.add(formulaire(), "connexion");
        corps.add(session(), "session");
        add(corps, BorderLayout.CENTER);
        cartes.show(corps, "connexion");
        enteteFormulaire();
    }

    private void enteteFormulaire() {
        entete("Administration", "Base des comptes de toutes les banques, règles de gestion, gros porteurs et protocole");
    }

    // ------------------------------------------------------------------ connexion

    private JComponent formulaire() {
        motDePasse.putClientProperty("JTextField.leadingIcon", Theme.icone("cadenas", 16));
        motDePasse.putClientProperty("JTextField.placeholderText", "Mot de passe administrateur");
        motDePasse.putClientProperty("FlatLaf.style", "showRevealButton: true; margin: 7,8,7,8");
        motDePasse.addActionListener(e -> connecter());
        connecter.addActionListener(e -> connecter());

        Surface carte = new Surface(new GridBagLayout()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(460, super.getPreferredSize().height);
            }
        };
        carte.setBorder(BorderFactory.createEmptyBorder(26, 30, 26, 30));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 18, 0);
        carte.add(pastille(), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 4, 0);
        carte.add(Ui.titre("Administration du serveur", 18f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 20, 0);
        carte.add(Ui.paragraphe("<html>Le mot de passe est affiché au démarrage du serveur (journal et barre "
                + "latérale), ou fixé par <code>-Dcotalis.admin.motDePasse</code>.</html>", 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        carte.add(Ui.discret("Mot de passe", 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        carte.add(motDePasse, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 18, 0);
        carte.add(indice, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        carte.add(connecter, c);

        JPanel centre = Ui.transparent(new GridBagLayout());
        centre.add(carte);
        return centre;
    }

    private static JComponent pastille() {
        JComponent i = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setPaint(new GradientPaint(0, 0, new Color(0xFB7185), 44, 44, TEINTE));
                g.fillRoundRect(0, 0, 44, 44, 13, 13);
                Theme.icone("cadenas", 24, Color.WHITE).paintIcon(this, g, 10, 10);
                g.dispose();
            }
        };
        i.setPreferredSize(new Dimension(44, 44));
        i.setMinimumSize(new Dimension(44, 44));
        JPanel p = Ui.transparent(new BorderLayout());
        p.add(i, BorderLayout.WEST);
        return p;
    }

    @Override
    void afficher(String sousPage) {
        if (jeton == null) {
            cartes.show(corps, "connexion");
            enteteFormulaire();
            String local = ServeurBourse.motDePasseAdmin();
            if (local != null && Reseau.estLocale(app.hote())) {
                if (motDePasse.getPassword().length == 0) {
                    motDePasse.setText(local);
                }
                indice.setText("Serveur démarré sur ce poste : mot de passe rempli automatiquement.");
            } else {
                indice.setText(" ");
            }
            motDePasse.requestFocusInWindow();
            return;
        }
        cartes.show(corps, "session");
        if (sousPage != null) {
            ouvrirOnglet(sousPage);
        }
        majEntete();
        rafraichissement.start();
        rafraichir();
    }

    @Override
    String sousPage() {
        return jeton == null ? null : ONGLETS[onglets.choix()];
    }

    @Override
    void quitter() {
        rafraichissement.stop();
    }

    private void connecter() {
        if (!connecter.isEnabled()) {
            return;
        }
        String mdp = new String(motDePasse.getPassword());
        if (mdp.isEmpty()) {
            motDePasse.requestFocusInWindow();
            return;
        }
        String h = app.hote();
        int p = app.port();
        connecter.setEnabled(false);
        connecter.setText("Connexion…");
        Ui.enFond(this, () -> {
            AdministrationService a = (AdministrationService) Reseau.registre(h, p).lookup(AdministrationService.NOM_REGISTRE);
            return new Object[]{a, a.connecter(mdp)};
        }, r -> {
            remettreBouton();
            admin = (AdministrationService) r[0];
            jeton = (String) r[1];
            motDePasse.setText("");
            cartes.show(corps, "session");
            app.indiquer("admin", () -> TEINTE);
            majEntete();
            chargerParametres();
            rafraichissement.start();
            rafraichir();
            sousPageChangee();
            Toast.succes(this, "Administration ouverte", "Connecté au serveur " + h + ":" + p + ".");
        }, ex -> {
            remettreBouton();
            Ui.erreur(this, ex);
        });
    }

    private void remettreBouton() {
        connecter.setEnabled(true);
        connecter.setText("Se connecter");
    }

    private void deconnecter(String titre, String message, boolean erreur) {
        if (jeton == null) {
            return;
        }
        rafraichissement.stop();
        AdministrationService a = admin;
        String j = jeton;
        admin = null;
        jeton = null;
        parametres = null;
        new Thread(() -> {
            try {
                a.deconnecter(j);
            } catch (Exception ignored) {
                // serveur arrêté
            }
        }, "admin-deconnexion").start();
        app.indiquer("admin", null);
        cartes.show(corps, "connexion");
        enteteFormulaire();
        sousPageChangee();
        if (erreur) {
            Toast.erreur(this, titre, message);
        } else {
            Toast.info(this, titre, message);
        }
    }

    /** Erreur d'un appel : retour à la connexion si la session a expiré, sinon notification. */
    private void echec(Throwable ex) {
        if (ex instanceof SessionExpiree) {
            deconnecter("Session d'administration expirée", ex.getMessage() + " Reconnectez-vous.", true);
        } else {
            Ui.erreur(this, ex);
        }
    }

    /** Erreur d'un rafraîchissement périodique : seule l'expiration est signalée. */
    private void echecDiscret(Throwable ex) {
        if (ex instanceof SessionExpiree) {
            echec(ex);
        } else {
            jour.setEtat("Serveur injoignable", Theme::baisse, false);
        }
    }

    @Override
    void liberer() {
        rafraichissement.stop();
        AdministrationService a = admin;
        String j = jeton;
        if (j != null && a != null) {
            Thread t = new Thread(() -> {
                try {
                    a.deconnecter(j);
                } catch (Exception ignored) {
                    // fermeture de l'application
                }
            }, "admin-fermeture");
            t.setDaemon(true);
            t.start();
        }
    }

    // ------------------------------------------------------------------ session

    private JComponent session() {
        pages.ajouter("comptes", pageComptes());
        pages.ajouter("regles", pageRegles());
        pages.ajouter("porteurs", pagePorteurs());
        pages.ajouter("journal", pageJournal());
        pages.ajouter("espace", pageEspace());
        onglets.setFont(Theme.police(Font.BOLD, 13f));
        onglets.setPreferredSize(new Dimension(560, 38));
        onglets.surChangement(i -> {
            pages.afficher(ONGLETS[i]);
            majEntete();
            rafraichir();
            sousPageChangee();
        });
        jour.setEtat("Jour de bourse…", Theme::texteDiscret, false);
        deconnexion.addActionListener(e -> deconnecter("Administration fermée", "Session d'administration terminée.", false));
        return pages;
    }

    private void ouvrirOnglet(String nom) {
        for (int i = 0; i < ONGLETS.length; i++) {
            if (ONGLETS[i].equals(nom)) {
                onglets.setChoix(i);
            }
        }
    }

    private void majEntete() {
        if (jeton == null) {
            return;
        }
        String sous = switch (ONGLETS[onglets.choix()]) {
            case "regles" -> "Règles de gestion appliquées par toutes les banques, en jours de bourse simulés";
            case "porteurs" -> "Gros porteurs automatiques du serveur : une activité par investisseur";
            case "journal" -> "Requêtes du protocole traitées par les banques, les plus récentes d'abord";
            case "espace" -> "Contenu de l'espace de tuples partagé par le marché et les banques";
            default -> "Comptes clients de toutes les banques, ouverts puis clôturés";
        };
        entete("Administration", sous, onglets, jour, deconnexion);
    }

    /** Rafraîchit la date simulée et les données de l'onglet affiché. */
    private void rafraichir() {
        if (jeton == null) {
            return;
        }
        appel("calendrier", () -> admin.calendrier(), this::appliquerDate);
        switch (ONGLETS[onglets.choix()]) {
            case "comptes" -> chargerComptes();
            case "porteurs" -> appel("robots", () -> admin.robots(jeton), this::appliquerRobots);
            case "journal" -> {
                if (journalDirect.estActif()) {
                    appel("journal", () -> admin.journal(jeton), this::appliquerJournal);
                }
            }
            case "espace" -> appel("espace", () -> admin.espace(jeton), this::appliquerEspace);
            default -> { }
        }
    }

    /** Appel périodique, sans recouvrement : ignoré si le précédent du même genre n'est pas revenu. */
    private <T> void appel(String genre, Ui.Tache<T> tache, java.util.function.Consumer<T> succes) {
        if (!enCours.add(genre)) {
            return;
        }
        String j = jeton;
        Ui.enFond(this, tache, r -> {
            enCours.remove(genre);
            if (jeton != null && jeton.equals(j)) {
                succes.accept(r);
            }
        }, ex -> {
            enCours.remove(genre);
            if (jeton != null && jeton.equals(j)) {
                echecDiscret(ex);
            }
        });
    }

    private void appliquerDate(DateSimulee d) {
        if (d == null) {
            return;
        }
        jour.setEtat(d.libelle() + (d.finDeMois() ? " · fin de mois" : ""), d.finDeMois() ? Theme::ambre : Theme::accent, true);
        jour.setToolTipText("Jour de bourse simulé n° " + d.pas() + " (un pas de cotation = un jour ouvré)");
    }

    // ------------------------------------------------------------------ comptes

    private static String etat(ResumeCompte r) {
        if (r.clos()) {
            return "Clos";
        }
        if (r.fermable()) {
            return "Fermable";
        }
        return r.joursDebiteur() >= 0 ? "Débiteur" : "Ouvert";
    }

    private JComponent pageComptes() {
        Ui.largeurs(tableComptes, 100, 90, 150, 110, 115, 95, 60, 95, 95, 100);
        modeleComptes.teinter(r -> r.clos() ? null
                : r.fermable() ? Theme.alpha(Theme.baisse(), Theme.sombre() ? 38 : 26)
                : r.joursDebiteur() >= 0 ? Theme.alpha(Theme.ambre(), Theme.sombre() ? 22 : 18) : null);
        tableComptes.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                majSelection();
            }
        });
        afficherClos.setOpaque(false);
        afficherClos.addActionListener(e -> appliquerComptes(comptes));
        fermerCompte.setEnabled(false);
        Ui.aConfirmer(fermerNegatifs, "Confirmer la fermeture ?", this::fermerNegatifs);
        Ui.aConfirmer(fermerCompte, "Confirmer ?", this::fermerSelection);

        Surface carte = new Surface(new BorderLayout(0, 10));
        carte.add(Surface.entete("Comptes clients", "banque", Ui.ligne(14, resumeComptes, afficherClos)), BorderLayout.NORTH);
        carte.add(modeleComptes.creerDefilement(), BorderLayout.CENTER);

        JPanel actions = Ui.transparent(new BorderLayout(14, 0));
        actions.add(detailCompte, BorderLayout.CENTER);
        actions.add(Ui.ligne(10, fermerCompte, fermerNegatifs), BorderLayout.EAST);
        JPanel legende = Ui.ligne(16,
                legende(Theme.alpha(Theme.baisse(), 120), "Fermable : débiteur depuis au moins N jours"),
                legende(Theme.alpha(Theme.ambre(), 120), "Débiteur"));
        JPanel bas = Ui.transparent(new BorderLayout(0, 8));
        bas.add(actions, BorderLayout.NORTH);
        bas.add(legende, BorderLayout.SOUTH);
        carte.add(bas, BorderLayout.SOUTH);
        return carte;
    }

    private static JComponent legende(Color couleur, String texte) {
        JComponent pastille = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(couleur);
                g.fillRoundRect(0, 2, 14, 10, 4, 4);
                g.dispose();
            }
        };
        pastille.setPreferredSize(new Dimension(14, 14));
        return Ui.ligne(6, pastille, Ui.discret(texte, 11.5f));
    }

    private void chargerComptes() {
        appel("comptes", () -> admin.comptes(jeton), this::appliquerComptes);
    }

    private void appliquerComptes(List<ResumeCompte> liste) {
        comptes = liste;
        List<ResumeCompte> affiches = afficherClos.isSelected() ? liste : liste.stream().filter(r -> !r.clos()).toList();
        ResumeCompte choisi = selection();
        if (!Objects.equals(affiches, modeleComptes.lignes())) {
            modeleComptes.setLignes(affiches);
            if (choisi != null) {
                for (int i = 0; i < affiches.size(); i++) {
                    ResumeCompte r = affiches.get(i);
                    if (r.banque().equals(choisi.banque()) && r.identifiant().equals(choisi.identifiant())) {
                        int v = tableComptes.convertRowIndexToView(i);
                        tableComptes.getSelectionModel().setSelectionInterval(v, v);
                        break;
                    }
                }
            }
        }
        long ouverts = liste.stream().filter(r -> !r.clos()).count();
        long debiteurs = liste.stream().filter(r -> !r.clos() && r.joursDebiteur() >= 0).count();
        long fermables = liste.stream().filter(r -> !r.clos() && r.fermable()).count();
        long clos = liste.size() - ouverts;
        resumeComptes.setText(ouverts + " ouvert(s) · " + debiteurs + " débiteur(s) · " + fermables + " fermable(s) · "
                + clos + " clos");
        fermerNegatifs.setEnabled(fermables > 0 || fermerNegatifs.getText().startsWith("Confirmer"));
        majSelection();
    }

    private ResumeCompte selection() {
        int l = tableComptes.getSelectedRow();
        if (l < 0) {
            return null;
        }
        int m = tableComptes.convertRowIndexToModel(l);
        return m < modeleComptes.getRowCount() ? modeleComptes.ligne(m) : null;
    }

    /** Compte visé par « Fermer ce compte » : figé pendant la confirmation, même si la sélection change. */
    private ResumeCompte compteVise;

    private void majSelection() {
        ResumeCompte r = selection();
        boolean arme = fermerCompte.getText().startsWith("Confirmer");
        if (!arme) {
            compteVise = r;
        }
        fermerCompte.setEnabled(arme || (r != null && r.fermable() && !r.clos()));
        String n = parametres == null ? "N" : String.valueOf(parametres.joursDecouvertMax());
        fermerCompte.setToolTipText("Seuls les comptes débiteurs depuis au moins " + n + " jours de bourse peuvent être fermés.");
        if (r == null) {
            detailCompte.setText("Sélectionnez un compte pour le détail. Les titres d'un compte fermé sont vendus, "
                    + "ses ordres annulés et ses engagements réglés.");
        } else if (r.clos()) {
            detailCompte.setText(r.identifiant() + " (" + r.banque() + ") : clôturé" + (r.cloture() != null ? " — " + r.cloture() : "") + ".");
        } else {
            detailCompte.setText(r.titulaire() + " · " + r.positions() + " ligne(s), " + r.engagements()
                    + " engagement(s) à terme · " + (r.joursDebiteur() >= 0 ? "débiteur depuis " + r.joursDebiteur() + " j"
                    : "créditeur") + " · inactif depuis " + r.joursInactivite() + " j");
        }
    }

    private void fermerNegatifs() {
        fermerNegatifs.setEnabled(false);
        Ui.enFond(this, () -> admin.fermerComptesNegatifs(jeton), fermes -> {
            fermerNegatifs.setEnabled(true);
            if (fermes.isEmpty()) {
                Toast.info(this, "Aucun compte fermé", "Aucun compte n'est débiteur depuis assez longtemps.");
            } else {
                Toast.succes(this, fermes.size() + " compte(s) fermé(s)", String.join(" · ", fermes));
                fermes.forEach(f -> System.out.println("[Administration] " + f));
            }
            chargerComptes();
        }, ex -> {
            fermerNegatifs.setEnabled(true);
            echec(ex);
        });
    }

    private void fermerSelection() {
        ResumeCompte r = compteVise;
        if (r == null) {
            return;
        }
        fermerCompte.setEnabled(false);
        Ui.enFond(this, () -> admin.fermerCompte(jeton, r.banque(), r.identifiant()), message -> {
            Toast.succes(this, "Compte " + r.identifiant() + " fermé", message);
            chargerComptes();
        }, ex -> {
            majSelection();
            echec(ex);
        });
    }

    // ------------------------------------------------------------------ règles

    private JComponent pageRegles() {
        seuilInactivite.setColumns(10);
        Surface carte = new Surface(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 14, 0);
        carte.add(Surface.entete("Règles de gestion", "tableau", null), c);
        regle(carte, c, "N — jours de découvert", joursDecouvert,
                "Un compte débiteur depuis N jours de bourse reçoit une alerte et peut être fermé par l'administrateur.");
        regle(carte, c, "M — jours d'inactivité", joursInactivite,
                "Alerte au client si ses liquidités dépassent le seuil sans aucune opération depuis M jours.");
        regle(carte, c, "Seuil d'inactivité (€)", seuilInactivite,
                "Montant de liquidités au-delà duquel l'inactivité est signalée.");
        c.gridx = 0;
        c.gridwidth = 2;
        c.gridy++;
        c.insets = new Insets(6, 0, 10, 0);
        carte.add(reglesActuelles, c);
        JButton recharger = Ui.boutonSecondaire("Annuler les modifications", "retour");
        recharger.addActionListener(e -> chargerParametres());
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        carte.add(Ui.ligne(10, enregistrerRegles, recharger), c);
        enregistrerRegles.addActionListener(e -> enregistrerRegles());
        seuilInactivite.addActionListener(e -> enregistrerRegles());

        JPanel colonne = Ui.transparent(new BorderLayout());
        JPanel largeur = Ui.transparent(new BorderLayout());
        largeur.add(carte, BorderLayout.CENTER);
        largeur.setPreferredSize(new Dimension(640, largeur.getPreferredSize().height));
        colonne.add(largeur, BorderLayout.WEST);
        JPanel haut = Ui.transparent(new BorderLayout());
        haut.add(colonne, BorderLayout.NORTH);
        return Ui.defilementVertical(haut);
    }

    private static void regle(JPanel p, GridBagConstraints c, String libelle, JComponent champ, String explication) {
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 0;
        c.insets = new Insets(0, 0, 4, 16);
        JLabel l = new JLabel(libelle);
        l.setFont(Theme.police(Font.BOLD, 13f));
        p.add(l, c);
        c.gridx = 1;
        c.weightx = 1;
        c.insets = new Insets(0, 0, 4, 0);
        JPanel cadre = Ui.transparent(new BorderLayout());
        champ.setPreferredSize(new Dimension(160, champ.getPreferredSize().height + 4));
        cadre.add(champ, BorderLayout.WEST);
        p.add(cadre, c);
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(0, 0, 16, 0);
        p.add(Ui.paragraphe(explication, 11.5f), c);
    }

    private void chargerParametres() {
        if (jeton == null) {
            return;
        }
        Ui.enFond(this, () -> admin.parametres(jeton), this::appliquerParametres, this::echec);
    }

    private void appliquerParametres(ParametresGestion p) {
        parametres = p;
        joursDecouvert.setValue(p.joursDecouvertMax());
        joursInactivite.setValue(p.joursInactivite());
        seuilInactivite.setText(Ui.saisieMontant(p.seuilInactivite()));
        reglesActuelles.setText("En vigueur : N = " + p.joursDecouvertMax() + " jours, M = " + p.joursInactivite()
                + " jours, seuil = " + Ui.euros(p.seuilInactivite()) + ".");
        fermerNegatifs.setText(fermerNegatifs.getText().startsWith("Confirmer") ? fermerNegatifs.getText()
                : "Fermer les comptes négatifs depuis " + p.joursDecouvertMax() + " j");
        majSelection();
    }

    private void enregistrerRegles() {
        double seuil = Ui.montant(seuilInactivite.getText());
        if (!(seuil >= 0)) {
            Toast.erreur(this, "Seuil invalide", "Indiquez un montant positif ou nul.");
            seuilInactivite.requestFocusInWindow();
            return;
        }
        ParametresGestion p = new ParametresGestion(((Number) joursDecouvert.getValue()).intValue(),
                ((Number) joursInactivite.getValue()).intValue(), seuil);
        enregistrerRegles.setEnabled(false);
        Ui.enFond(this, () -> {
            admin.modifierParametres(jeton, p);
            return admin.parametres(jeton);
        }, enregistres -> {
            enregistrerRegles.setEnabled(true);
            appliquerParametres(enregistres);
            Toast.succes(this, "Règles enregistrées", "N = " + enregistres.joursDecouvertMax() + " j, M = "
                    + enregistres.joursInactivite() + " j, seuil " + Ui.euros(enregistres.seuilInactivite()));
            chargerComptes();
        }, ex -> {
            enregistrerRegles.setEnabled(true);
            echec(ex);
        });
    }

    // ------------------------------------------------------------------ gros porteurs automatiques

    private JComponent pagePorteurs() {
        listeRobots.setLayout(new BoxLayout(listeRobots, BoxLayout.Y_AXIS));
        listeRobots.setOpaque(false);
        listeRobots.add(robotsVide);
        JPanel haut = Ui.transparent(new BorderLayout());
        haut.add(listeRobots, BorderLayout.NORTH);
        Surface carte = new Surface(new BorderLayout(0, 12));
        carte.add(Surface.entete("Gros porteurs automatiques", "eclair", resumeRobots), BorderLayout.NORTH);
        carte.add(Ui.defilementVertical(haut), BorderLayout.CENTER);
        carte.add(Ui.discret("Un gros porteur suspendu cesse de passer des ordres ; ses positions sont conservées.", 11.5f),
                BorderLayout.SOUTH);
        return carte;
    }

    private void appliquerRobots(List<InfoRobot> robots) {
        Set<String> noms = new HashSet<>();
        boolean change = false;
        for (InfoRobot r : robots) {
            noms.add(r.nom());
            RangeeRobot rangee = rangees.get(r.nom());
            if (rangee == null) {
                rangee = new RangeeRobot(r.nom());
                rangees.put(r.nom(), rangee);
                change = true;
            }
            rangee.maj(r);
        }
        change |= rangees.keySet().retainAll(noms);
        if (change || listeRobots.getComponentCount() != Math.max(1, rangees.size() * 2)) {
            listeRobots.removeAll();
            if (rangees.isEmpty()) {
                listeRobots.add(robotsVide);
            }
            for (RangeeRobot rr : rangees.values()) {
                listeRobots.add(rr);
                listeRobots.add(javax.swing.Box.createVerticalStrut(10));
            }
            listeRobots.revalidate();
            listeRobots.repaint();
        }
        long actifs = robots.stream().filter(InfoRobot::actif).count();
        resumeRobots.setText(robots.size() + " gros porteur(s) · " + actifs + " actif(s)");
    }

    /** Un gros porteur automatique : nom, stratégie, chiffres et interrupteur actif / suspendu. */
    private final class RangeeRobot extends Surface {
        private final String nom;
        private final Badge strategie = new Badge();
        private final Badge etat = new Badge();
        private final JLabel description = Ui.paragraphe(" ", 12f);
        private final JLabel chiffres = new JLabel(" ");
        private final JLabel dernier = Ui.discret(" ", 11.5f);
        private final Interrupteur actif = new Interrupteur("Actif");
        /** Jusqu'à cet instant, l'état renvoyé par le serveur n'écrase pas le choix qui vient d'être fait. */
        private long attenteJusqua;

        RangeeRobot(String nom) {
            super(new BorderLayout(16, 0));
            this.nom = nom;
            setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel titre = Ui.titre(nom, 14.5f);
            JPanel ligne1 = Ui.ligne(10, titre, strategie, etat);
            chiffres.setFont(Theme.chiffres(12.5f));
            JPanel textes = Ui.transparent(new GridBagLayout());
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = 0;
            c.weightx = 1;
            c.anchor = GridBagConstraints.WEST;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, -6, 4, 0);
            textes.add(ligne1, c);
            c.gridy++;
            c.insets = new Insets(0, 0, 4, 0);
            textes.add(description, c);
            c.gridy++;
            textes.add(chiffres, c);
            c.gridy++;
            c.insets = new Insets(0, 0, 0, 0);
            textes.add(dernier, c);
            add(textes, BorderLayout.CENTER);
            JPanel droite = Ui.transparent(new GridBagLayout());
            droite.add(actif);
            add(droite, BorderLayout.EAST);
            actif.surChangement(this::basculer);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        void maj(InfoRobot r) {
            strategie.set(r.strategie() == null ? "—" : r.strategie(), Theme.accent());
            description.setText(r.description() == null ? " " : r.description());
            chiffres.setText("Valeur " + Ui.eurosCompact(r.valeur()) + "   ·   " + Ui.entier(r.ordres()) + " ordre(s)");
            dernier.setText(r.dernierOrdre() == null || r.dernierOrdre().isBlank() ? "Aucun ordre pour l'instant"
                    : "Dernier ordre : " + r.dernierOrdre());
            if (System.currentTimeMillis() >= attenteJusqua) {
                actif.setActif(r.actif());
                etat.set(r.actif() ? "Actif" : "Suspendu", r.actif() ? Theme.hausse() : Theme.ambre());
            }
        }

        private void basculer(boolean valeur) {
            attenteJusqua = System.currentTimeMillis() + 4000;
            etat.set(valeur ? "Actif" : "Suspendu", valeur ? Theme.hausse() : Theme.ambre());
            actif.setEnabled(false);
            Ui.enFond(EcranAdministration.this, () -> {
                admin.activerRobot(jeton, nom, valeur);
                return null;
            }, r -> {
                actif.setEnabled(true);
                Toast.info(EcranAdministration.this, nom + (valeur ? " réactivé" : " suspendu"),
                        valeur ? "Le gros porteur reprend sa stratégie." : "Il ne passe plus d'ordres jusqu'à sa réactivation.");
            }, ex -> {
                actif.setEnabled(true);
                attenteJusqua = 0;
                actif.setActif(!valeur);
                etat.set(!valeur ? "Actif" : "Suspendu", !valeur ? Theme.hausse() : Theme.ambre());
                echec(ex);
            });
        }
    }

    // ------------------------------------------------------------------ journal

    private static String statut(Statut s) {
        if (s == null) {
            return "—";
        }
        return switch (s) {
            case OK -> "OK";
            case REFUS -> "Refus";
            case SESSION_EXPIREE -> "Session expirée";
            case NON_ENREGISTREE -> "Non enregistrée";
            case ERREUR -> "Erreur";
        };
    }

    private JComponent pageJournal() {
        JTable t = modeleJournal.creerTable();
        Ui.largeurs(t, 100, 100, 160, 60, 160, 110, 260, 90);
        journalDirect.setActif(true);
        journalDirect.surChangement(a -> {
            if (a) {
                rafraichir();
            }
        });
        filtreJournal.setColumns(26);
        filtreJournal.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filtrerJournal();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filtrerJournal();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filtrerJournal();
            }
        });
        Surface carte = new Surface(new BorderLayout(0, 10));
        carte.add(Surface.entete("Journal des requêtes", "historique", Ui.ligne(14, resumeJournal, filtreJournal, journalDirect)),
                BorderLayout.NORTH);
        carte.add(modeleJournal.creerDefilement(), BorderLayout.CENTER);
        return carte;
    }

    private void appliquerJournal(List<TraceRequete> traces) {
        journal = traces;
        filtrerJournal();
    }

    private void filtrerJournal() {
        String f = filtreJournal.getText().trim().toLowerCase(Locale.ROOT);
        List<TraceRequete> affiches = f.isEmpty() ? journal : journal.stream().filter(t -> {
            EnTete e = t.entete();
            String texte = (t.banque() + " " + (e == null ? "" : e.type() + " " + e.emetteur()) + " "
                    + statut(t.statut()) + " " + t.message()).toLowerCase(Locale.ROOT);
            return texte.contains(f);
        }).toList();
        if (!Objects.equals(affiches, modeleJournal.lignes())) {
            modeleJournal.setLignes(affiches);
        }
        long refus = journal.stream().filter(t -> t.statut() != null && t.statut() != Statut.OK).count();
        resumeJournal.setText(affiches.size() + " requête(s)" + (f.isEmpty() ? "" : " sur " + journal.size())
                + " · " + refus + " non abouties");
    }

    // ------------------------------------------------------------------ espace de tuples

    private JComponent pageEspace() {
        repartitionEspace.setLibelleCentre("classes");
        JTable t = modeleEspace.creerTable();
        Ui.largeurs(t, 280, 120, 100);
        Surface carteDonut = Surface.avecTitre("Répartition", "repartition", repartitionEspace);
        carteDonut.setPreferredSize(new Dimension(420, 0));
        Surface carteTable = new Surface(new BorderLayout(0, 10));
        carteTable.add(Surface.entete("Contenu de l'espace de tuples", "serveur", resumeEspace), BorderLayout.NORTH);
        carteTable.add(modeleEspace.creerDefilement(), BorderLayout.CENTER);
        carteTable.add(Ui.paragraphe("Nombre d'entrées présentes par classe : cours publiés, influences des gros "
                + "porteurs, enregistrements en attente…", 11.5f), BorderLayout.SOUTH);
        JPanel page = Ui.transparent(new BorderLayout(14, 0));
        page.add(carteTable, BorderLayout.CENTER);
        page.add(carteDonut, BorderLayout.EAST);
        return page;
    }

    private void appliquerEspace(Map<String, Integer> contenu) {
        long total = contenu.values().stream().mapToLong(Integer::longValue).sum();
        List<Entree> lignes = new ArrayList<>();
        Map<String, Double> parts = new LinkedHashMap<>();
        contenu.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .forEach(e -> {
                    String classe = e.getKey().substring(e.getKey().lastIndexOf('.') + 1);
                    lignes.add(new Entree(classe, e.getValue(), total == 0 ? 0 : e.getValue() * 100.0 / total));
                    if (e.getValue() > 0) {
                        parts.merge(classe.length() > 16 ? classe.substring(0, 15) + "…" : classe,
                                e.getValue().doubleValue(), Double::sum);
                    }
                });
        modeleEspace.setLignes(lignes);
        repartitionEspace.setValeurs(parts);
        resumeEspace.setText(Ui.entier(total) + " entrée(s) · " + contenu.size() + " classe(s)");
    }
}
