package bourse.commun;

import bourse.protocole.TraceRequete;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/**
 * Administration de la base des comptes, pour toutes les banques : liste des comptes,
 * fermeture des comptes négatifs depuis N jours, règles de gestion, gros porteurs
 * automatiques, journal du protocole et contenu de l'espace de tuples.
 *
 * <p>Accès par mot de passe administrateur ({@code -Dcotalis.admin.motDePasse}, sinon tiré
 * au hasard et affiché dans le journal du serveur).</p>
 */
public interface AdministrationService extends Remote {

    String NOM_REGISTRE = "Administration";

    /** Renvoie un jeton de session d'administration. */
    String connecter(String motDePasse) throws RemoteException, BourseException;

    void deconnecter(String jeton) throws RemoteException;

    /** Tous les comptes clients (ouverts puis clôturés), toutes banques confondues. */
    List<ResumeCompte> comptes(String jeton) throws RemoteException, BourseException;

    /**
     * Ferme tous les comptes débiteurs depuis au moins N jours : titres vendus, ordres
     * annulés, engagements réglés, puis clôture.
     *
     * @return description de chaque compte fermé
     */
    List<String> fermerComptesNegatifs(String jeton) throws RemoteException, BourseException;

    /** Ferme un compte précis, à condition qu'il soit débiteur depuis au moins N jours. */
    String fermerCompte(String jeton, String banque, String identifiant) throws RemoteException, BourseException;

    ParametresGestion parametres(String jeton) throws RemoteException, BourseException;

    void modifierParametres(String jeton, ParametresGestion parametres) throws RemoteException, BourseException;

    /** Gros porteurs automatiques du serveur. */
    List<InfoRobot> robots(String jeton) throws RemoteException, BourseException;

    void activerRobot(String jeton, String nom, boolean actif) throws RemoteException, BourseException;

    /** Dernières requêtes traitées par les banques (les plus récentes d'abord). */
    List<TraceRequete> journal(String jeton) throws RemoteException, BourseException;

    /** Contenu de l'espace de tuples : nombre d'entrées par classe. */
    Map<String, Integer> espace(String jeton) throws RemoteException, BourseException;

    DateSimulee calendrier() throws RemoteException;
}
