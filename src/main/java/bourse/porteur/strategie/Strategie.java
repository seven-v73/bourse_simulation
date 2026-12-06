package bourse.porteur.strategie;

import java.util.List;

/**
 * Comportement algorithmique d'un gros porteur. À chaque tour (toutes les une à deux
 * secondes), l'activité du gros porteur présente la situation du marché et de son compte ;
 * la stratégie répond par les ordres massifs à passer maintenant (souvent aucun).
 *
 * <p>Pour ajouter un comportement : implémenter cette interface et l'enregistrer dans
 * {@link Strategies}. Une stratégie garde son propre état d'un tour à l'autre (phase en
 * cours, titre visé...) : chaque gros porteur a sa propre instance.</p>
 */
public interface Strategie {

    String nom();

    String description();

    List<Decision> decider(Contexte contexte);
}
