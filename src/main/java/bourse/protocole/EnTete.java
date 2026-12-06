package bourse.protocole;

import java.io.Serializable;

/**
 * En-tête d'une requête : tout ce qu'il faut pour l'acheminer, l'authentifier et la
 * tracer, indépendamment de son corps.
 *
 * @param version    version du protocole ({@link Requete#VERSION})
 * @param type       opération demandée
 * @param numero     numéro de la requête chez l'émetteur, repris dans la réponse
 * @param emetteur   activité émettrice (« client alice », « web 192.168.1.20 »...)
 * @param jeton      jeton de session (null pour les requêtes non authentifiées)
 * @param horodatage instant d'émission (millisecondes depuis l'époque)
 */
public record EnTete(int version, TypeRequete type, long numero, String emetteur, String jeton, long horodatage)
        implements Serializable {

    /** En-tête sans le jeton, pour les journaux. */
    @Override
    public String toString() {
        return String.format("v%d %s #%d de %s%s", version, type, numero, emetteur, jeton == null ? "" : " [session]");
    }
}
