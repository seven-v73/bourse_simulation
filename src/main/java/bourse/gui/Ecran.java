package bourse.gui;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.List;

/**
 * Un écran de l'application, affiché dans la fenêtre unique : il fournit le titre,
 * le sous-titre et les actions de l'en-tête commun, et peut avoir des sous-pages
 * (onglets) enregistrées dans l'historique de navigation.
 */
abstract class Ecran extends JPanel {

    Lanceur app;
    private String titre = "";
    private String sousTitre = " ";
    private List<JComponent> actions = List.of();

    Ecran() {
        super(new BorderLayout());
        setOpaque(false);
    }

    /** Met à jour l'en-tête commun (titre, sous-titre, actions à droite). */
    final void entete(String titre, String sousTitre, JComponent... actions) {
        this.titre = titre;
        this.sousTitre = sousTitre == null || sousTitre.isEmpty() ? " " : sousTitre;
        this.actions = List.of(actions);
        if (app != null) {
            app.enteteChangee(this);
        }
    }

    final String titre() {
        return titre;
    }

    final String sousTitre() {
        return sousTitre;
    }

    final List<JComponent> actions() {
        return actions;
    }

    /** Appelé à chaque arrivée sur l'écran ; {@code sousPage} vaut null pour la page par défaut. */
    void afficher(String sousPage) {
    }

    /** Sous-page courante, enregistrée dans l'historique (null : aucune). */
    String sousPage() {
        return null;
    }

    /** Appelé quand l'utilisateur quitte l'écran pour un autre. */
    void quitter() {
    }

    /** Fermeture de l'application : désabonnements, arrêt des tâches. */
    void liberer() {
    }

    /** À appeler quand l'utilisateur change d'onglet dans l'écran : l'historique le retient. */
    final void sousPageChangee() {
        if (app != null) {
            app.sousPageChangee(this);
        }
    }
}
