package bourse.gui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Navigation de la fenêtre unique : « Retour » ramène toujours quelque part de sensé")
class NavigationTest {

    /** Écrans qui ont des onglets en ce moment (le client connecté, par exemple). */
    private final Set<String> avecOnglets = new HashSet<>();
    private final Navigation nav = new Navigation(id -> !avecOnglets.contains(id));

    /** Simule la fenêtre : va vers le chemin demandé s'il y a lieu. */
    private void aller(String chemin) {
        String c = nav.aller(chemin);
        if (c != null) {
            nav.affiche(c);
        }
    }

    private String retour() {
        String c = nav.retour();
        if (c != null) {
            nav.affiche(c);
        }
        return c;
    }

    @Test
    @DisplayName("Parcours entre écrans puis retours successifs, dans l'ordre inverse")
    void parcours() {
        aller("accueil");
        assertFalse(nav.peutRevenir());
        aller("marche");
        aller("porteur");
        aller("client");
        assertEquals("porteur", nav.precedent());
        assertEquals("porteur", retour());
        assertEquals("marche", retour());
        assertEquals("accueil", retour());
        assertNull(retour());
        assertEquals("accueil", nav.courant());
    }

    @Test
    @DisplayName("Changer d'onglet est retenu ; la connexion (apparition des onglets) ne l'est pas")
    void onglets() {
        aller("accueil");
        aller("client");
        avecOnglets.add("client");
        assertTrue(nav.sousPageChangee("client/tableau"));
        assertEquals(List.of("accueil"), nav.pile(), "la connexion ne crée pas d'étape");
        nav.sousPageChangee("client/marche");
        nav.sousPageChangee("client/ordres");
        assertEquals("client/marche", retour());
        assertEquals("client/tableau", retour());
        assertEquals("accueil", retour());
    }

    @Test
    @DisplayName("Revenir sur un écran sans onglet où l'on est déjà est sauté")
    void etapesInutilesSautees() {
        aller("accueil");
        aller("client");
        avecOnglets.add("client");
        nav.sousPageChangee("client/tableau");
        nav.sousPageChangee("client/marche");
        // Déconnexion : les onglets disparaissent, l'écran revient au formulaire.
        avecOnglets.remove("client");
        assertTrue(nav.sousPageChangee("client"));
        assertEquals("accueil", retour(), "« client/tableau » et « client/marche » mènent au même formulaire");
    }

    @Test
    @DisplayName("Un clic sur l'entrée de l'écran courant ne fait rien ; un onglet précis, si")
    void memeEcran() {
        aller("client");
        avecOnglets.add("client");
        nav.sousPageChangee("client/tableau");
        assertNull(nav.aller("client"));
        assertNull(nav.aller("client/tableau"));
        assertEquals("client/marche", nav.aller("client/marche"));
    }

    @Test
    @DisplayName("L'historique est borné à " + Navigation.MAX + " étapes, sans doublons consécutifs")
    void borne() {
        aller("accueil");
        for (int i = 0; i < 200; i++) {
            aller(i % 2 == 0 ? "marche" : "porteur");
        }
        assertEquals(Navigation.MAX, nav.pile().size());
        aller("client");
        aller("client");
        assertEquals(Navigation.MAX, nav.pile().size());
    }
}
