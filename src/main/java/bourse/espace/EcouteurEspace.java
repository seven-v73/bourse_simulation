package bourse.espace;

import java.rmi.Remote;
import java.rmi.RemoteException;

/**
 * Écouteur d'événements de l'espace (l'équivalent de {@code RemoteEventListener} dans
 * JavaSpaces) : appelé à chaque écriture d'une entrée correspondant au gabarit d'une
 * inscription faite avec {@link EspaceService#notifier}.
 */
public interface EcouteurEspace extends Remote {

    /**
     * @param inscription numéro de bail de l'inscription
     * @param sequence    numéro d'ordre de l'événement pour cette inscription (croissant)
     * @param entree      copie de l'entrée écrite
     */
    void entreeEcrite(long inscription, long sequence, Entree entree) throws RemoteException;
}
