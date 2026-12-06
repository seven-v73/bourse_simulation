package bourse.protocole;

import java.io.Serializable;

/**
 * En-tête d'une réponse.
 *
 * @param numero      numéro de la requête à laquelle elle répond
 * @param message     motif du refus (null si OK)
 * @param dureeMicros durée de traitement par la banque
 */
public record EnTeteReponse(int version, long numero, Statut statut, String message, long horodatage,
                            long dureeMicros) implements Serializable {
}
