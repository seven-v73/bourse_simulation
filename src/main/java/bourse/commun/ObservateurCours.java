package bourse.commun;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/** Callback distant : notifié à chaque mise à jour des cours. */
public interface ObservateurCours extends Remote {
    void coursMisAJour(List<InfoTitre> titres) throws RemoteException;
}
