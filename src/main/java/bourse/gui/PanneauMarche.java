package bourse.gui;

import bourse.commun.InfoTitre;

import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static bourse.gui.ModeleTable.Format.BADGE;
import static bourse.gui.ModeleTable.Format.CODE;
import static bourse.gui.ModeleTable.Format.DISCRET;
import static bourse.gui.ModeleTable.Format.ETIQUETTE;
import static bourse.gui.ModeleTable.Format.EUROS;
import static bourse.gui.ModeleTable.Format.SPARK;
import static bourse.gui.ModeleTable.col;
import static bourse.gui.ModeleTable.flash;

/** Carte « cotations » (tableau avec tendances) et graphique du titre sélectionné. */
final class PanneauMarche extends JPanel {

    private final HistoriqueCours historique;
    private final ModeleTable<InfoTitre> modele;
    private final JTable table;
    private final GraphiqueCours graphique;
    private final List<Consumer<String>> ecouteurs = new ArrayList<>();
    private List<InfoTitre> titres = List.of();

    PanneauMarche(HistoriqueCours historique) {
        super(new BorderLayout());
        setOpaque(false);
        this.historique = historique;
        modele = new ModeleTable<>(InfoTitre::code,
                col("Code", CODE, InfoTitre::code),
                col("Libellé", DISCRET, InfoTitre::libelle),
                col("Type", ETIQUETTE, t -> t.type().libelle()),
                col("Tendance", SPARK, t -> historique.derniers(t.code(), 60)),
                flash("Cours", EUROS, InfoTitre::cours),
                flash("Variation", BADGE, InfoTitre::variation));
        table = modele.creerTable();
        Ui.largeurs(table, 70, 230, 110, 130, 110, 110);
        graphique = new GraphiqueCours(historique);

        table.getSelectionModel().addListSelectionListener(e -> {
            int l = table.getSelectedRow();
            if (!e.getValueIsAdjusting() && l >= 0) {
                String code = modele.ligne(table.convertRowIndexToModel(l)).code();
                graphique.selectionner(code);
                ecouteurs.forEach(c -> c.accept(code));
            }
        });

        Surface carteTable = Surface.avecTitre("Cotations", "marche", modele.creerDefilement());
        carteTable.setPreferredSize(new Dimension(0, 445));
        carteTable.setMinimumSize(new Dimension(0, 160));
        graphique.setMinimumSize(new Dimension(0, 200));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, carteTable, graphique);
        split.setResizeWeight(0); // le tableau garde sa hauteur, le graphique prend le reste
        split.setBorder(null);
        split.setOpaque(false);
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);
    }

    /** À appeler sur le fil graphique, après avoir mis à jour l'historique. */
    void mettreAJour(List<InfoTitre> nouveaux) {
        titres = nouveaux;
        modele.setLignes(nouveaux);
        if (table.getSelectedRow() < 0 && !nouveaux.isEmpty()) {
            table.setRowSelectionInterval(0, 0);
        }
        graphique.rafraichir();
    }

    List<InfoTitre> titres() {
        return titres;
    }

    /** Appelé avec le code du titre quand l'utilisateur sélectionne une ligne. */
    void surSelection(Consumer<String> ecouteur) {
        ecouteurs.add(ecouteur);
    }

    void selectionner(String code) {
        for (int i = 0; i < titres.size(); i++) {
            if (titres.get(i).code().equals(code)) {
                int vue = table.convertRowIndexToView(i);
                if (table.getSelectedRow() != vue) {
                    table.setRowSelectionInterval(vue, vue);
                }
                return;
            }
        }
    }
}
