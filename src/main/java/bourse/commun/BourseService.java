package bourse.commun;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/**
 * Service distant du marché. Les banques y passent les ordres de leurs clients
 * (côté serveur) ; les gros porteurs y accèdent directement.
 */
public interface BourseService extends Remote {

    String NOM_REGISTRE = "Bourse";

    List<InfoTitre> listerTitres() throws RemoteException;

    /** Derniers cours de chaque titre (du plus ancien au plus récent), par code. */
    Map<String, double[]> historiques() throws RemoteException;

    InfoTitre consulterTitre(String code) throws RemoteException, BourseException;

    /**
     * Ouvre le compte d'un gros porteur, ou le rouvre s'il existe (le mot de passe doit
     * alors correspondre, et le capital indiqué est ignoré). Renvoie un jeton de session.
     */
    String connecterGrosPorteur(String nom, String motDePasse, double capitalInitial)
            throws RemoteException, BourseException;

    /** Ordre massif passé directement sur le marché : il fait bouger le cours. */
    ExecutionOrdre ordreGrosPorteur(String jeton, String code, Sens sens, long quantite)
            throws RemoteException, BourseException;

    EtatCompte compteGrosPorteur(String jeton) throws RemoteException, BourseException;

    void abonner(ObservateurCours observateur) throws RemoteException;

    void desabonner(ObservateurCours observateur) throws RemoteException;

    /** Dernières interventions des gros porteurs (les plus anciennes d'abord). */
    List<InfluenceInfo> influences() throws RemoteException;

    /** Stratégies automatiques proposées aux gros porteurs. */
    List<InfoStrategie> strategies() throws RemoteException;

    /** Jour de bourse simulé. */
    DateSimulee calendrier() throws RemoteException;
}
