package bourse.gui;

import bourse.commun.Consultation;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.Operation;
import bourse.commun.ProfilGestion;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTable;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static bourse.gui.ModeleTable.Format.DISCRET;
import static bourse.gui.ModeleTable.Format.SIGNE_EUROS;
import static bourse.gui.ModeleTable.Format.TEXTE;
import static bourse.gui.ModeleTable.col;

/**
 * Onglet « Compte » de la session client : virement vers un autre client, gestion
 * différenciée (découvert autorisé, virement automatique du portefeuille vers le compte),
 * consultation (situation et 10 dernières opérations) et clôture du compte.
 */
final class PageCompte extends JPanel {

    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final SessionClient session;

    // Virement
    private final DefaultComboBoxModel<String> banques = new DefaultComboBoxModel<>();
    private final JTextField destinataire = Ui.champ("Identifiant du bénéficiaire", "utilisateur");
    private final JTextField montantVirement = Ui.champ("Montant en €", "pieces");
    private final JTextField motif = Ui.champ("Motif (facultatif)", null);
    private final JButton virer = Ui.boutonPrincipal("Envoyer le virement", "retrait", Theme.accent());
    private final JLabel dispoVirement = Ui.paragraphe(" ", 11.5f);

    // Profil de gestion
    private final JTextField decouvert = Ui.champ("0 : aucun découvert", "pieces");
    private final JLabel decouvertMax = Ui.discret(" ", 11.5f);
    private final Interrupteur virementAuto = new Interrupteur("Virement automatique");
    private final JTextField seuil = Ui.champ("Seuil bas en €", null);
    private final JTextField cible = Ui.champ("Montant cible en €", null);
    private final DefaultComboBoxModel<String> sources = new DefaultComboBoxModel<>();
    private final JComboBox<String> comboSource = new JComboBox<>(sources);
    private final JButton enregistrerProfil = Ui.boutonPrincipal("Enregistrer le profil", "valide", Theme.accent());
    private boolean profilCharge;
    private double maximum = Double.NaN;

    // Consultation
    private final JLabel vSolde = valeur();
    private final JLabel vDecouvert = valeur();
    private final JLabel vDisponible = valeur();
    private final JLabel vEngagements = valeur();
    private final JLabel vTotal = valeur();
    private final JLabel vJour = valeur();
    private final ModeleTable<Operation> modeleOperations = new ModeleTable<>(null,
            col("Date", DISCRET, o -> HORODATAGE.format(o.date())),
            col("Opération", TEXTE, Operation::libelle),
            col("Montant", SIGNE_EUROS, Operation::montant));
    private volatile boolean consultationEnCours;

    // Clôture
    private final JPasswordField motDePasse = new JPasswordField();
    private final JButton cloturer = Ui.boutonPrincipal("Clôturer mon compte", "croix", Theme.boutonBaisse());
    private final JLabel conditions = Ui.paragraphe(" ", 12f);

    PageCompte(SessionClient session) {
        super(new BorderLayout());
        setOpaque(false);
        this.session = session;

        JPanel gauche = Ui.transparent(new BorderLayout(0, 14));
        gauche.add(carteVirement(), BorderLayout.NORTH);
        gauche.add(carteProfil(), BorderLayout.CENTER);
        JPanel colGauche = Ui.transparent(new BorderLayout());
        colGauche.add(gauche, BorderLayout.NORTH);

        JPanel droite = Ui.transparent(new BorderLayout(0, 14));
        droite.add(carteConsultation(), BorderLayout.CENTER);
        droite.add(carteCloture(), BorderLayout.SOUTH);

        JPanel colonnes = Ui.transparent(new GridLayout(1, 2, 14, 0));
        colonnes.add(colGauche);
        colonnes.add(droite);
        add(Ui.defilementVertical(colonnes), BorderLayout.CENTER);
    }

    private static JLabel valeur() {
        JLabel l = new JLabel("—");
        l.setFont(Theme.chiffres(14f));
        return l;
    }

    /** Contraintes d'une grille à deux colonnes. */
    private static GridBagConstraints grille() {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 12, 0);
        return c;
    }

    /** Libellé puis champ, dans la colonne {@code colonne} (0 ou 1) ou sur toute la largeur (-1). */
    private static void champ(JPanel p, GridBagConstraints c, int colonne, String libelle, JComponent composant) {
        int ligne = c.gridy;
        c.gridwidth = colonne < 0 ? 2 : 1;
        c.gridx = Math.max(0, colonne);
        int gauche = colonne == 1 ? 6 : 0;
        int droite = colonne == 0 ? 6 : 0;
        c.insets = new Insets(0, gauche, 5, droite);
        p.add(Ui.discret(libelle, 12.5f), c);
        c.gridy = ligne + 1;
        c.insets = new Insets(0, gauche, 12, droite);
        p.add(composant, c);
        c.gridy = colonne == 0 ? ligne : ligne + 2;
        c.gridx = 0;
        c.gridwidth = 2;
    }

    private JComponent carteVirement() {
        Surface s = new Surface(new GridBagLayout());
        GridBagConstraints c = grille();
        s.add(Surface.entete("Virement", "retrait", null), c);
        c.gridy++;
        JComboBox<String> comboBanques = new JComboBox<>(banques);
        champ(s, c, 0, "Banque du bénéficiaire", comboBanques);
        champ(s, c, 1, "Identifiant", destinataire);
        champ(s, c, 0, "Montant (€)", montantVirement);
        champ(s, c, 1, "Motif", motif);
        c.insets = new Insets(0, 0, 6, 0);
        s.add(virer, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        s.add(dispoVirement, c);
        virer.addActionListener(e -> virer());
        montantVirement.addActionListener(e -> virer());
        motif.addActionListener(e -> virer());
        return s;
    }

    private JComponent carteProfil() {
        Surface s = new Surface(new GridBagLayout());
        GridBagConstraints c = grille();
        s.add(Surface.entete("Gestion différenciée", "banque", null), c);
        c.gridy++;
        champ(s, c, -1, "Découvert autorisé (€)", decouvert);
        c.insets = new Insets(-6, 0, 14, 0);
        s.add(decouvertMax, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        s.add(virementAuto, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        s.add(Ui.paragraphe("Portefeuille → compte : quand vos liquidités passent sous le seuil bas, la banque "
                + "vend des titres du portefeuille source pour les remonter au montant cible.", 11.5f), c);
        c.gridy++;
        champ(s, c, 0, "Seuil bas (€)", seuil);
        champ(s, c, 1, "Montant cible (€)", cible);
        champ(s, c, -1, "Portefeuille source", comboSource);
        c.insets = new Insets(0, 0, 0, 0);
        s.add(enregistrerProfil, c);
        virementAuto.surChangement(a -> majChampsAuto());
        majChampsAuto();
        enregistrerProfil.addActionListener(e -> enregistrerProfil());
        return s;
    }

    private void majChampsAuto() {
        boolean a = virementAuto.estActif();
        seuil.setEnabled(a);
        cible.setEnabled(a);
        comboSource.setEnabled(a);
    }

    private JComponent carteConsultation() {
        JPanel chiffres = Ui.transparent(new GridLayout(2, 3, 12, 10));
        chiffres.add(bloc("Solde", vSolde));
        chiffres.add(bloc("Découvert autorisé", vDecouvert));
        chiffres.add(bloc("Disponible", vDisponible));
        chiffres.add(bloc("Règlements à terme", vEngagements));
        chiffres.add(bloc("Valeur nette", vTotal));
        chiffres.add(bloc("Jour de bourse", vJour));
        JTable t = modeleOperations.creerTable();
        Ui.largeurs(t, 105, 170, 110);
        JPanel bas = Ui.transparent(new BorderLayout(0, 6));
        bas.add(Ui.discret("10 dernières opérations", 12.5f), BorderLayout.NORTH);
        JComponent defil = modeleOperations.creerDefilement();
        defil.setPreferredSize(new Dimension(0, 230));
        bas.add(defil, BorderLayout.CENTER);
        JPanel corps = Ui.transparent(new BorderLayout(0, 14));
        corps.add(chiffres, BorderLayout.NORTH);
        corps.add(bas, BorderLayout.CENTER);
        return Surface.avecTitre("Consultation du compte", "historique", corps);
    }

    private static JComponent bloc(String libelle, JLabel valeur) {
        JPanel p = Ui.transparent(new BorderLayout(0, 2));
        p.add(Ui.discret(libelle, 11.5f), BorderLayout.NORTH);
        p.add(valeur, BorderLayout.CENTER);
        return p;
    }

    private JComponent carteCloture() {
        Surface s = new Surface(new GridBagLayout());
        GridBagConstraints c = grille();
        s.add(Surface.entete("Clôturer le compte", "sortie", null), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 8, 0);
        s.add(Ui.paragraphe("Aucun titre, ordre en attente ou engagement à terme ne doit rester, et le solde "
                + "ne doit pas être négatif. Le solde restant vous est restitué.", 12f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 10, 0);
        s.add(conditions, c);
        c.gridy++;
        motDePasse.putClientProperty("JTextField.placeholderText", "Mot de passe, pour confirmer");
        motDePasse.putClientProperty("JTextField.leadingIcon", Theme.icone("cadenas", 16));
        motDePasse.putClientProperty("FlatLaf.style", "showRevealButton: true; margin: 6,8,6,8");
        c.gridwidth = 1;
        c.insets = new Insets(0, 0, 0, 6);
        s.add(motDePasse, c);
        c.gridx = 1;
        c.weightx = 0;
        c.insets = new Insets(0, 6, 0, 0);
        s.add(cloturer, c);
        Ui.aConfirmer(cloturer, "Confirmer la clôture ?", this::cloturer);
        conditions.putClientProperty("FlatLaf.style", null);
        return s;
    }

    // ------------------------------------------------------------------ données

    /** Chargements initiaux : banques du réseau et découvert maximal de la banque. */
    void demarrer(String nomBanque) {
        Ui.enFond(this, () -> new Object[]{session.banque().banques(), session.banque().decouvertMaximum()}, r -> {
            @SuppressWarnings("unchecked")
            List<String> noms = (List<String>) r[0];
            banques.removeAllElements();
            noms.forEach(banques::addElement);
            banques.setSelectedItem(noms.contains(nomBanque) ? nomBanque : noms.isEmpty() ? null : noms.get(0));
            maximum = (Double) r[1];
            decouvertMax.setText(maximum > 0 ? "Maximum accordé par " + nomBanque + " : " + Ui.euros(maximum)
                    : nomBanque + " n'accorde pas de découvert.");
            decouvert.setEnabled(maximum > 0);
        }, session::echecDiscret);
    }

    /** Nouvel état du compte (rappel temps réel ou rechargement). */
    void majEtat(EtatCompte e) {
        vSolde.setText(Ui.euros(e.liquidites()));
        vSolde.setForeground(e.liquidites() < 0 ? Theme.baisse() : Theme.texte());
        vDecouvert.setText(e.decouvertAutorise() > 0 ? Ui.euros(e.decouvertAutorise()) : "Aucun");
        vDisponible.setText(Ui.euros(e.disponible()));
        double reglements = e.soldeEngagements();
        vEngagements.setText(e.engagements().isEmpty() ? "Aucun" : (reglements > 0 ? "+" : "") + Ui.euros(reglements));
        vEngagements.setForeground(e.engagements().isEmpty() ? Theme.texte() : Theme.couleur(reglements));
        vTotal.setText(Ui.euros(e.valeurTotale()));
        vJour.setText(e.date() == null ? "—" : e.date().libelle());
        dispoVirement.setText("Disponible pour un virement : " + Ui.euros(e.disponible())
                + (e.decouvertAutorise() > 0 ? " (découvert compris)" : ""));

        List<String> noms = new ArrayList<>();
        for (EtatPortefeuille p : e.portefeuilles()) {
            noms.add(p.nom());
        }
        List<String> actuels = new ArrayList<>();
        for (int i = 0; i < sources.getSize(); i++) {
            actuels.add(sources.getElementAt(i));
        }
        if (!actuels.equals(noms)) {
            Object choisi = sources.getSelectedItem();
            sources.removeAllElements();
            noms.forEach(sources::addElement);
            if (choisi != null && noms.contains(choisi)) {
                sources.setSelectedItem(choisi);
            }
        }
        if (!profilCharge && e.profil() != null) {
            remplirProfil(e.profil());
        }

        long lignes = e.portefeuilles().stream().mapToLong(p -> p.positions().size()).sum();
        List<String> manque = new ArrayList<>();
        if (lignes > 0) {
            manque.add(lignes + " ligne(s) de titres");
        }
        if (!e.ordres().isEmpty()) {
            manque.add(e.ordres().size() + " ordre(s) en attente");
        }
        if (!e.engagements().isEmpty()) {
            manque.add(e.engagements().size() + " engagement(s) à terme");
        }
        if (e.liquidites() < 0) {
            manque.add("solde négatif");
        }
        if (manque.isEmpty()) {
            conditions.setText("Votre compte peut être clôturé : " + Ui.euros(e.liquidites()) + " vous seront restitués.");
            conditions.setForeground(Theme.hausse());
        } else {
            conditions.setText("Clôture impossible pour l'instant : " + String.join(", ", manque) + ".");
            conditions.setForeground(Theme.ambre());
        }
    }

    private void remplirProfil(ProfilGestion p) {
        profilCharge = true;
        decouvert.setText(Ui.saisieMontant(p.decouvertAutorise()));
        virementAuto.setActif(p.virementAutomatique());
        seuil.setText(Ui.saisieMontant(p.seuilBas()));
        cible.setText(Ui.saisieMontant(p.montantCible()));
        if (p.portefeuilleSource() != null) {
            boolean present = false;
            for (int i = 0; i < sources.getSize(); i++) {
                present |= sources.getElementAt(i).equals(p.portefeuilleSource());
            }
            if (!present) {
                sources.addElement(p.portefeuilleSource());
            }
            sources.setSelectedItem(p.portefeuilleSource());
        }
        majChampsAuto();
    }

    /** Situation et 10 dernières opérations, relues à la banque. */
    void chargerConsultation() {
        if (consultationEnCours) {
            return;
        }
        consultationEnCours = true;
        Ui.enFond(this, () -> {
            try {
                return session.banque().consulter(session.jeton());
            } finally {
                consultationEnCours = false;
            }
        }, (Consultation c) -> {
            majEtat(c.etat());
            modeleOperations.setLignes(c.dernieresOperations());
        }, session::echecDiscret);
    }

    // ------------------------------------------------------------------ actions

    private void virer() {
        String banque = (String) banques.getSelectedItem();
        String id = destinataire.getText().trim();
        double montant = Ui.montant(montantVirement.getText());
        if (banque == null) {
            Toast.erreur(this, "Banque manquante", "Choisissez la banque du bénéficiaire.");
            return;
        }
        if (id.isEmpty()) {
            destinataire.requestFocusInWindow();
            Toast.erreur(this, "Bénéficiaire manquant", "Indiquez l'identifiant du bénéficiaire.");
            return;
        }
        if (!(montant > 0)) {
            montantVirement.requestFocusInWindow();
            Toast.erreur(this, "Montant invalide", "Indiquez un montant positif.");
            return;
        }
        String m = motif.getText().trim();
        virer.setEnabled(false);
        Ui.enFond(this, () -> {
            session.banque().virer(session.jeton(), banque, id, montant, m);
            return null;
        }, r -> {
            virer.setEnabled(true);
            montantVirement.setText("");
            motif.setText("");
            Toast.succes(this, "Virement de " + Ui.euros(montant) + " envoyé", "À " + id + " chez " + banque
                    + (m.isEmpty() ? "" : " · « " + m + " »"));
            session.operationFaite();
            chargerConsultation();
        }, ex -> {
            virer.setEnabled(true);
            session.echec(ex);
        });
    }

    private void enregistrerProfil() {
        double d = decouvert.getText().isBlank() ? 0 : Ui.montant(decouvert.getText());
        if (!(d >= 0)) {
            Toast.erreur(this, "Découvert invalide", "Indiquez un montant positif ou nul.");
            return;
        }
        if (!Double.isNaN(maximum) && d > maximum + 1e-9) {
            Toast.erreur(this, "Découvert trop élevé", "Le maximum accordé par la banque est de " + Ui.euros(maximum) + ".");
            return;
        }
        boolean auto = virementAuto.estActif();
        double s = Ui.montant(seuil.getText());
        double c = Ui.montant(cible.getText());
        String source = (String) sources.getSelectedItem();
        if (auto) {
            if (!(s >= 0) || !(c > 0)) {
                Toast.erreur(this, "Montants invalides", "Indiquez le seuil bas et le montant cible.");
                return;
            }
            if (c <= s) {
                Toast.erreur(this, "Montant cible trop bas", "Le montant cible doit dépasser le seuil bas.");
                return;
            }
            if (source == null) {
                Toast.erreur(this, "Portefeuille manquant", "Choisissez le portefeuille dont les titres seront vendus.");
                return;
            }
        }
        ProfilGestion defaut = ProfilGestion.parDefaut();
        ProfilGestion p = new ProfilGestion(d, auto, s >= 0 ? s : defaut.seuilBas(), c > 0 ? c : defaut.montantCible(),
                source != null ? source : defaut.portefeuilleSource());
        enregistrerProfil.setEnabled(false);
        Ui.enFond(this, () -> {
            session.banque().definirProfil(session.jeton(), p);
            return session.banque().profil(session.jeton());
        }, enregistre -> {
            enregistrerProfil.setEnabled(true);
            remplirProfil(enregistre);
            Toast.succes(this, "Profil de gestion enregistré", (enregistre.decouvertAutorise() > 0
                    ? "Découvert autorisé : " + Ui.euros(enregistre.decouvertAutorise()) : "Aucun découvert")
                    + (enregistre.virementAutomatique() ? " · virement automatique actif" : ""));
            session.rafraichirCompte();
        }, ex -> {
            enregistrerProfil.setEnabled(true);
            session.echec(ex);
        });
    }

    private void cloturer() {
        String mdp = new String(motDePasse.getPassword());
        if (mdp.isEmpty()) {
            motDePasse.requestFocusInWindow();
            Toast.erreur(this, "Mot de passe requis", "Saisissez votre mot de passe pour confirmer la clôture.");
            return;
        }
        cloturer.setEnabled(false);
        Ui.enFond(this, () -> {
            double solde = session.banque().consulterCompte(session.jeton()).liquidites();
            session.banque().cloturer(session.jeton(), mdp);
            return solde;
        }, solde -> {
            motDePasse.setText("");
            session.compteCloture(solde);
        }, ex -> {
            cloturer.setEnabled(true);
            session.echec(ex);
        });
    }
}
