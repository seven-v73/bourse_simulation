package bourse.espace;

import java.io.Serializable;

/**
 * Entrée d'un espace de tuples, l'équivalent de {@code net.jini.core.entry.Entry} dans
 * JavaSpaces.
 *
 * <p>Mêmes règles que JavaSpaces : une entrée est une classe publique avec un constructeur
 * public sans argument, dont les champs publics, non statiques, non transitoires et non
 * finals sont des objets sérialisables (types enveloppes, pas de types primitifs). Utilisée
 * comme <em>gabarit</em>, une entrée sélectionne les entrées de sa classe (ou d'une
 * sous-classe) dont chaque champ non {@code null} du gabarit est égal ({@code equals}) ; un
 * champ {@code null} accepte toutes les valeurs.</p>
 */
public interface Entree extends Serializable {
}
