package bourse.commun;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/** Service distant d'une banque : gestion des comptes et portefeuilles de ses clients. */
public interface BanqueService extends Remote {

    /** Préfixe des noms de banques dans le registre RMI ("Banque/BanqueAlpha"...). */
    String PREFIXE_REGISTRE = "Banque/";

    String getNom() throws RemoteException;

    /** Description des conditions tarifaires. */
    String conditions() throws RemoteException;

    /** Authentifie le client et renvoie un jeton de session. */
    String connecter(String identifiant, String motDePasse) throws RemoteException, BourseException;

    /**
     * Ouvre un compte en ligne (crédité d'un dépôt de bienvenue fictif) et connecte
     * aussitôt le nouveau client.
     *
     * @return le jeton de session
     */
    String inscrire(String identifiant, String nom, String motDePasse) throws RemoteException, BourseException;

    void deconnecter(String jeton) throws RemoteException;

    EtatCompte consulterCompte(String jeton) throws RemoteException, BourseException;

    List<Operation> historique(String jeton) throws RemoteException, BourseException;

    List<InfoTitre> cours() throws RemoteException;

    /** Derniers cours de chaque titre, par code. */
    Map<String, double[]> historiques() throws RemoteException;

    void creerPortefeuille(String jeton, String nom) throws RemoteException, BourseException;

    ExecutionOrdre acheter(String jeton, String portefeuille, String code, long quantite)
            throws RemoteException, BourseException;

    ExecutionOrdre vendre(String jeton, String portefeuille, String code, long quantite)
            throws RemoteException, BourseException;

    /**
     * Place un ordre conditionnel (à cours limité ou stop), conservé par la banque et
     * exécuté au marché dès que sa condition est remplie.
     *
     * @param prix limite ou seuil de déclenchement, en euros (arrondi au centime)
     */
    OrdreEnAttente placerOrdre(String jeton, String portefeuille, String code, Sens sens, long quantite,
                               TypeOrdre type, double prix) throws RemoteException, BourseException;

    /** Annule un ordre en attente (les ordres en attente figurent dans {@link EtatCompte#ordres()}). */
    void annulerOrdre(String jeton, long id) throws RemoteException, BourseException;

    /** Évolution récente de la valeur totale du compte. */
    Evolution evolution(String jeton) throws RemoteException, BourseException;

    void deposer(String jeton, double montant) throws RemoteException, BourseException;

    void retirer(String jeton, double montant) throws RemoteException, BourseException;

    /** Suivi en temps réel de la valorisation du compte. */
    void abonner(String jeton, ObservateurCompte observateur) throws RemoteException, BourseException;

    void desabonner(String jeton, ObservateurCompte observateur) throws RemoteException;
}
