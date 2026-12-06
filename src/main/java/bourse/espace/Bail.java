package bourse.espace;

import java.io.Serializable;

/**
 * Bail d'une entrée ou d'une inscription à des événements (l'équivalent de
 * {@code net.jini.core.lease.Lease}) : passé son échéance, l'entrée disparaît de l'espace.
 *
 * @param id       numéro du bail, pour le renouveler ou l'annuler
 * @param echeance instant d'expiration (millisecondes depuis l'époque), {@link Long#MAX_VALUE} : jamais
 */
public record Bail(long id, long echeance) implements Serializable {
}
