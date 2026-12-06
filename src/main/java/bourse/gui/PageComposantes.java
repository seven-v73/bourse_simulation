package bourse.gui;

import bourse.commun.Composante;
import bourse.commun.Composantes;
import bourse.commun.InfluenceInfo;
import bourse.commun.Sens;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static bourse.gui.ModeleTable.Format.BADGE;
import static bourse.gui.ModeleTable.Format.CODE;
import static bourse.gui.ModeleTable.Format.DISCRET;
import static bourse.gui.ModeleTable.Format.ENTIER;
import static bourse.gui.ModeleTable.Format.EUROS;
import static bourse.gui.ModeleTable.Format.TEXTE;
import static bourse.gui.ModeleTable.col;

/**
 * Onglet « Graphique » de la session client : évolution des composantes des portefeuilles
 * en fonction des actions des gros porteurs (courbes et marqueurs), et liste de ces
 * interventions sur les titres détenus.
 */
final class PageComposantes extends JPanel {

    private static final String TOUS = "Tous les portefeuilles";

    private final SessionClient session;
    private final GraphiqueComposantes graphique = new GraphiqueComposantes();
    private final DefaultComboBoxModel<String> portefeuilles = new DefaultComboBoxModel<>(new String[]{TOUS});
    private final Segmente mode = new Segmente(new String[]{"Base 100", "Valeur"}, Theme::accent, Theme::accent);
    private final JLabel resume = Ui.discret(" ", 12f);
    private final ModeleTable<InfluenceInfo> modele = new ModeleTable<>(null,
            col("Jour", DISCRET, InfluenceInfo::date),
            col("Gros porteur", TEXTE, InfluenceInfo::porteur),
            col("Titre", CODE, InfluenceInfo::code),
            col("Ordre", TEXTE, i -> i.sens() == Sens.ACHAT ? "Achat" : "Vente"),
            col("Quantité", ENTIER, InfluenceInfo::quantite),
            col("Cours avant", EUROS, InfluenceInfo::coursAvant),
            col("Cours après", EUROS, InfluenceInfo::coursApres),
            col("Impact", BADGE, InfluenceInfo::variationPourcent));
    private Composantes donnees;
    private volatile boolean enCours;

    PageComposantes(SessionClient session) {
        super(new BorderLayout(0, 14));
        setOpaque(false);
        this.session = session;

        JComboBox<String> combo = new JComboBox<>(portefeuilles);
        combo.addActionListener(e -> {
            Object choix = portefeuilles.getSelectedItem();
            graphique.setPortefeuille(choix == null || TOUS.equals(choix) ? null : choix.toString());
            majInterventions();
        });
        mode.setFont(Theme.police(java.awt.Font.BOLD, 12.5f));
        mode.setPreferredSize(new Dimension(190, 32));
        mode.setToolTipText("Base 100 : chaque cours rapporté à son premier jour affiché. Valeur : quantité × cours.");
        mode.surChangement(i -> graphique.setBaseCent(i == 0));
        JPanel controles = Ui.ligne(10, combo, mode);

        Surface carte = new Surface(new BorderLayout(0, 10));
        carte.add(Surface.entete("Composantes du portefeuille", "graphique", controles), BorderLayout.NORTH);
        carte.add(graphique, BorderLayout.CENTER);
        JPanel pied = Ui.transparent(new BorderLayout());
        pied.add(Ui.discret("▲ achat  ▼ vente d'un gros porteur sur ce titre  —  survolez un marqueur pour le détail", 11.5f),
                BorderLayout.WEST);
        pied.add(resume, BorderLayout.EAST);
        carte.add(pied, BorderLayout.SOUTH);

        JTable table = modele.creerTable();
        Ui.largeurs(table, 110, 170, 70, 70, 90, 100, 100, 100);
        Surface interventions = Surface.avecTitre("Interventions des gros porteurs sur vos titres", "eclair",
                modele.creerDefilement());
        interventions.setPreferredSize(new Dimension(0, 220));

        add(carte, BorderLayout.CENTER);
        add(interventions, BorderLayout.SOUTH);
    }

    /** Recharge les composantes (appelé à l'ouverture de l'onglet puis régulièrement). */
    void charger() {
        if (enCours) {
            return;
        }
        enCours = true;
        Ui.enFond(this, () -> {
            try {
                return session.banque().composantes(session.jeton());
            } finally {
                enCours = false;
            }
        }, this::appliquer, session::echecDiscret);
    }

    private void appliquer(Composantes c) {
        donnees = c;
        Set<String> noms = new LinkedHashSet<>();
        c.lignes().forEach(l -> noms.add(l.portefeuille()));
        List<String> attendus = new ArrayList<>();
        attendus.add(TOUS);
        attendus.addAll(noms);
        List<String> actuels = new ArrayList<>();
        for (int i = 0; i < portefeuilles.getSize(); i++) {
            actuels.add(portefeuilles.getElementAt(i));
        }
        if (!actuels.equals(attendus)) {
            Object choisi = portefeuilles.getSelectedItem();
            portefeuilles.removeAllElements();
            attendus.forEach(portefeuilles::addElement);
            portefeuilles.setSelectedItem(attendus.contains(choisi) ? choisi : TOUS);
        }
        graphique.setDonnees(c);
        majInterventions();
    }

    private void majInterventions() {
        if (donnees == null) {
            return;
        }
        Set<String> codes = new LinkedHashSet<>();
        for (Composante l : graphique.lignesAffichees()) {
            codes.add(l.code());
        }
        List<InfluenceInfo> liste = donnees.influences().stream()
                .filter(i -> codes.contains(i.code()))
                .sorted(Comparator.comparingLong(InfluenceInfo::pas).reversed())
                .toList();
        if (!Objects.equals(liste, modele.lignes())) {
            modele.setLignes(liste);
        }
        int n = graphique.lignesAffichees().size();
        resume.setText(n + " ligne(s)  ·  " + liste.size() + " intervention(s) de gros porteurs");
    }
}
