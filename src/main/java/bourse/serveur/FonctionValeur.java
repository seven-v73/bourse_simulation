package bourse.serveur;

import java.util.Random;

/**
 * Fonction paramétrique qui donne la valeur d'un titre sur le « marché international »,
 * pas après pas. Chaque titre a la sienne, appliquée par son gestionnaire de valeur (une
 * activité par titre). Pour une action ou une matière première, la valeur est un prix
 * (valeur fondamentale) ; pour une obligation, c'est le rendement exigé par le marché.
 *
 * <p>Pour ajouter un comportement : implémenter cette interface et l'enregistrer dans
 * {@link Fonctions#lire(String)} sous un nom utilisable dans le catalogue des titres.</p>
 */
public interface FonctionValeur {

    /**
     * @param precedente valeur au pas précédent
     * @param pas        numéro du nouveau pas
     * @param alea       source d'aléa
     * @return la valeur pour ce pas
     */
    double suivante(double precedente, long pas, Random alea);

    /** Écriture de la fonction, telle qu'on la retrouve dans le catalogue : « cycle(0.04, 120, 0.0002, 0.003) ». */
    String description();
}
