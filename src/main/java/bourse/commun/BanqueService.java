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

    // ------------------------------------------------------------------ protocole à en-tête

    /**
     * Point d'entrée du protocole : toute opération est une requête (en-tête + corps)
     * traitée par les activités de la banque. Les méthodes typées de cette interface
     * construisent ces mêmes requêtes.
     */
    bourse.protocole.Reponse traiter(bourse.protocole.Requete requete) throws RemoteException;

    // ------------------------------------------------------------------ opérations sur le compte

    /** Situation du compte et ses 10 dernières opérations. */
    Consultation consulter(String jeton) throws RemoteException, BourseException;

    /** Les 10 dernières opérations, les plus récentes d'abord. */
    List<Operation> dernieresOperations(String jeton) throws RemoteException, BourseException;

    /** Virement vers le compte d'un autre client, dans cette banque ou une autre. */
    void virer(String jeton, String banque, String identifiant, double montant, String motif)
            throws RemoteException, BourseException;

    /**
     * Clôture du compte par son titulaire (mot de passe redemandé) : aucun titre, ordre ou
     * engagement à terme ne doit rester, et le solde ne doit pas être négatif. Le solde
     * restant est restitué et la session fermée.
     */
    void cloturer(String jeton, String motDePasse) throws RemoteException, BourseException;

    /** Noms des banques du réseau (destinataires possibles d'un virement). */
    List<String> banques() throws RemoteException;

    // ------------------------------------------------------------------ gestion différenciée

    ProfilGestion profil(String jeton) throws RemoteException, BourseException;

    void definirProfil(String jeton, ProfilGestion profil) throws RemoteException, BourseException;

    /** Découvert maximal que cette banque accorde. */
    double decouvertMaximum() throws RemoteException;

    // ------------------------------------------------------------------ options à terme

    /**
     * Ordre à terme : exécuté au marché maintenant (les titres entrent ou sortent du
     * portefeuille), réglé en espèces à la fin du mois simulé.
     */
    EngagementTerme ordreATerme(String jeton, String portefeuille, String code, Sens sens, long quantite)
            throws RemoteException, BourseException;

    // ------------------------------------------------------------------ messages et suivi

    /** Messages de la banque, les plus récents d'abord. */
    List<MessageClient> messages(String jeton) throws RemoteException, BourseException;

    void marquerMessagesLus(String jeton) throws RemoteException, BourseException;

    /** Évolution de chaque composante des portefeuilles et interventions des gros porteurs. */
    Composantes composantes(String jeton) throws RemoteException, BourseException;

    /** Jour de bourse simulé. */
    DateSimulee calendrier() throws RemoteException;
}
