package bourse.gui;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

/**
 * Historique de navigation de la fenêtre : chemin courant ({@code "client"},
 * {@code "client/marche"}...) et pile des chemins quittés, pour « Retour ».
 * Sans dépendance à Swing : la fenêtre affiche ce que cette classe lui indique.
 */
final class Navigation {

    static final int MAX = 50;

    private final Deque<String> pile = new ArrayDeque<>();
    /** Pour un identifiant d'écran : vrai s'il n'a pas d'onglet en ce moment. */
    private final Predicate<String> sansOnglet;
    private String courant;

    Navigation(Predicate<String> sansOnglet) {
        this.sansOnglet = sansOnglet;
    }

    String courant() {
        return courant;
    }

    /** Chemin vers lequel « Retour » mènerait (null : aucun). */
    String precedent() {
        return pile.peek();
    }

    boolean peutRevenir() {
        return !pile.isEmpty();
    }

    List<String> pile() {
        return List.copyOf(pile);
    }

    /**
     * Demande d'aller vers {@code chemin}.
     *
     * @return le chemin à afficher, ou null s'il n'y a rien à faire (déjà affiché, ou clic
     * sur l'entrée de menu de l'écran courant)
     */
    String aller(String chemin) {
        if (chemin.equals(courant)) {
            return null;
        }
        if (courant != null && !chemin.contains("/") && id(chemin).equals(id(courant))) {
            return null;
        }
        empiler(courant);
        return chemin;
    }

    /** Chemin à afficher pour « Retour », ou null si l'historique est épuisé. */
    String retour() {
        while (!pile.isEmpty()) {
            String precedent = pile.pop();
            if (precedent.equals(courant)
                    || (courant != null && id(precedent).equals(id(courant)) && sansOnglet.test(id(precedent)))) {
                continue; // même écran, sans onglet : y revenir ne changerait rien
            }
            return precedent;
        }
        return null;
    }

    /** La fenêtre affiche désormais {@code chemin}. */
    void affiche(String chemin) {
        courant = chemin;
    }

    /**
     * L'écran courant a changé d'onglet de lui-même. Un changement d'onglet est retenu
     * pour « Retour » ; une connexion ou déconnexion (apparition ou disparition des onglets)
     * ne l'est pas.
     *
     * @return vrai si le chemin courant a changé
     */
    boolean sousPageChangee(String nouveau) {
        if (nouveau.equals(courant)) {
            return false;
        }
        if (courant != null && courant.contains("/") && nouveau.contains("/")) {
            empiler(courant);
        }
        courant = nouveau;
        return true;
    }

    private void empiler(String chemin) {
        if (chemin == null || chemin.equals(pile.peek())) {
            return;
        }
        pile.push(chemin);
        while (pile.size() > MAX) {
            pile.removeLast();
        }
    }

    static String id(String chemin) {
        int i = chemin.indexOf('/');
        return i < 0 ? chemin : chemin.substring(0, i);
    }
}
