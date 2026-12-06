package bourse.espace;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/**
 * Espace de tuples partagé, sur le modèle de l'interface {@code net.jini.space.JavaSpace}
 * (et de {@code JavaSpace05} pour les lectures groupées). Les participants (gestionnaires
 * de valeur des titres, gestionnaires de banque, gros porteurs, horloge du marché) ne
 * s'appellent jamais directement : ils écrivent des entrées et prennent celles qui les
 * concernent, éventuellement depuis une autre machine par RMI.
 *
 * <table>
 *   <caption>Correspondance avec JavaSpaces</caption>
 *   <tr><th>Cotalis</th><th>JavaSpaces</th></tr>
 *   <tr><td>{@link #ecrire}</td><td>{@code write(entry, txn, lease)}</td></tr>
 *   <tr><td>{@link #lire}</td><td>{@code read(tmpl, txn, timeout)}</td></tr>
 *   <tr><td>{@link #prendre}</td><td>{@code take(tmpl, txn, timeout)}</td></tr>
 *   <tr><td>{@link #lireSiPresent}, {@link #prendreSiPresent}</td><td>{@code readIfExists}, {@code takeIfExists}</td></tr>
 *   <tr><td>{@link #notifier}</td><td>{@code notify(tmpl, txn, listener, lease, handback)}</td></tr>
 *   <tr><td>{@link #lireTout}, {@link #prendreTout}</td><td>{@code JavaSpace05.contents}, {@code JavaSpace05.take}</td></tr>
 * </table>
 *
 * <p>Différence : pas de transactions distribuées (chaque opération est atomique à elle seule).</p>
 */
public interface EspaceService extends Remote {

    /** Nom de l'espace dans le registre RMI. */
    String NOM_REGISTRE = "Espace";
    /** Durée de bail ou d'attente illimitée. */
    long POUR_TOUJOURS = Long.MAX_VALUE;
    /** Attente nulle : la lecture rend tout de suite (null si rien ne correspond). */
    long SANS_ATTENTE = 0;

    /** Dépose une copie de l'entrée pour la durée donnée (en millisecondes). */
    Bail ecrire(Entree entree, long dureeMs) throws RemoteException;

    /** Copie d'une entrée correspondant au gabarit, en attendant au plus {@code attenteMs} (null : aucune). */
    <T extends Entree> T lire(T gabarit, long attenteMs) throws RemoteException, InterruptedException;

    /** Retire et rend une entrée correspondant au gabarit, en attendant au plus {@code attenteMs} (null : aucune). */
    <T extends Entree> T prendre(T gabarit, long attenteMs) throws RemoteException, InterruptedException;

    <T extends Entree> T lireSiPresent(T gabarit) throws RemoteException;

    <T extends Entree> T prendreSiPresent(T gabarit) throws RemoteException;

    /** Copies de toutes les entrées correspondantes (au plus {@code max}), des plus anciennes aux plus récentes. */
    <T extends Entree> List<T> lireTout(T gabarit, int max) throws RemoteException;

    /** Retire et rend toutes les entrées correspondantes (au plus {@code max}). */
    <T extends Entree> List<T> prendreTout(T gabarit, int max) throws RemoteException;

    /** Inscrit un écouteur, appelé à chaque nouvelle entrée correspondant au gabarit. */
    Bail notifier(Entree gabarit, EcouteurEspace ecouteur, long dureeMs) throws RemoteException;

    /** Prolonge un bail (entrée ou inscription). Faux si le bail est inconnu ou expiré. */
    boolean renouveler(long bail, long dureeMs) throws RemoteException;

    /** Met fin à un bail : l'entrée ou l'inscription disparaît. Faux si le bail est inconnu. */
    boolean annuler(long bail) throws RemoteException;

    /** Nombre d'entrées présentes, par classe d'entrée (nom simple). */
    Map<String, Integer> contenu() throws RemoteException;
}
