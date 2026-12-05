package bourse.commun;

import java.rmi.Remote;
import java.rmi.RemoteException;

/** Callback distant : notifié quand la valorisation du compte d'un client change. */
public interface ObservateurCompte extends Remote {
    void compteMisAJour(EtatCompte etat) throws RemoteException;
}
