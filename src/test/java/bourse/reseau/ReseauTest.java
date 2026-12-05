package bourse.reseau;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Réseau local : adresse annoncée et découverte des serveurs")
class ReseauTest {

    @Test
    @DisplayName("L'adresse annoncée n'est jamais une boucle locale tant qu'un réseau existe")
    void adresseLocale() {
        String a = Reseau.adresseLocale();
        assertFalse(a.startsWith("127."), a);
        assertTrue(Reseau.estLocale(a), "l'adresse choisie doit appartenir à cette machine");
        assertTrue(Reseau.estLocale("localhost"));
    }

    @Test
    @DisplayName("Un poste trouve le serveur par diffusion UDP, avec ses ports RMI et web")
    void decouverte() {
        Decouverte.repondre("10.9.8.7", 4321, 8765);
        List<Decouverte.Serveur> trouves = Decouverte.chercher(1500);
        assertTrue(trouves.stream().anyMatch(s -> s.hote().equals("10.9.8.7") && s.portRmi() == 4321 && s.portWeb() == 8765),
                "serveur annoncé introuvable : " + trouves);
    }
}
