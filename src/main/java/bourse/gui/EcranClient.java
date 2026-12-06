package bourse.gui;

import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.CardLayout;

/**
 * Espace client : formulaire de connexion tant qu'aucun client n'est connecté, puis la
 * session (tableau de bord, marché, ordres). La session reste ouverte quand on va
 * sur un autre écran : on la retrouve en revenant, jusqu'à « Se déconnecter ».
 */
final class EcranClient extends Ecran {

    private final CardLayout cartes = new CardLayout();
    private final JPanel corps = Ui.transparent(cartes);
    private FormulaireConnexion formulaire;
    private SessionClient session;

    EcranClient() {
        add(corps, BorderLayout.CENTER);
        enteteFormulaire();
    }

    private void enteteFormulaire() {
        entete("Espace client", "Connectez-vous à votre banque, ou ouvrez un compte en quelques secondes");
    }

    @Override
    void afficher(String sousPage) {
        if (formulaire == null) {
            formulaire = new FormulaireConnexion(() -> app.aller("accueil"), this::connecte);
            corps.add(formulaire, "connexion");
        }
        if (session != null) {
            cartes.show(corps, "session");
            session.ouvrirOnglet(sousPage == null ? session.onglet() : sousPage);
        } else {
            cartes.show(corps, "connexion");
            enteteFormulaire();
            formulaire.preparer(app.hote(), app.port());
        }
    }

    @Override
    String sousPage() {
        return session == null ? null : session.onglet();
    }

    private void connecte(FormulaireConnexion.Offre offre, String jeton, String nouveauClient) {
        session = new SessionClient(this, offre.service(), jeton, offre.nom());
        corps.add(session, "session");
        cartes.show(corps, "session");
        session.majEntete();
        session.demarrer(nouveauClient);
        app.indiquer("client", Theme::hausse);
        sousPageChangee();
    }

    /** « Se déconnecter » : fin de session, retour au formulaire dans le même écran. */
    void deconnecter() {
        deconnecter("Déconnecté", "À bientôt !", false);
    }

    /** La banque a clos la session (inactivité, durée maximale) : retour au formulaire. */
    void sessionExpiree(String message) {
        deconnecter("Session expirée", message + " Reconnectez-vous pour continuer.", true);
    }

    /** Le client a clôturé son compte : fin de session, puis retour à l'accueil de l'application. */
    void compteCloture(String message) {
        deconnecter("Compte clôturé", message, false);
        app.aller("accueil");
    }

    private void deconnecter(String titre, String message, boolean erreur) {
        if (session == null) {
            return;
        }
        session.fermer();
        corps.remove(session);
        session = null;
        app.indiquer("client", null);
        formulaire.reinitialiser();
        cartes.show(corps, "connexion");
        enteteFormulaire();
        formulaire.preparer(app.hote(), app.port());
        sousPageChangee();
        if (erreur) {
            Toast.erreur(this, titre, message);
        } else {
            Toast.info(this, titre, message);
        }
    }

    @Override
    void liberer() {
        if (session != null) {
            session.fermer();
        }
    }
}
