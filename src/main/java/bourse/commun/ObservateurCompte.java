package bourse.commun;

import java.rmi.Remote;
import java.rmi.RemoteException;

/** Callback distant : notifié quand la valorisation du compte d'un client change, et des messages de la banque. */
public interface ObservateurCompte extends Remote {

    void compteMisAJour(EtatCompte etat) throws RemoteException;

    /** Message de la banque (alerte de découvert, virement automatique, règlement à terme...). */
    void messageRecu(MessageClient message) throws RemoteException;
}
