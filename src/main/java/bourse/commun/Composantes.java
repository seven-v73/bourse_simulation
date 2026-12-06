package bourse.commun;

import java.io.Serializable;
import java.util.List;

/**
 * Évolution de chaque composante des portefeuilles d'un client, avec les interventions
 * des gros porteurs sur ces titres pendant la même période.
 *
 * @param pasFin dernier pas de cotation des historiques
 */
public record Composantes(long pasFin, List<Composante> lignes, List<InfluenceInfo> influences)
        implements Serializable {
}
