package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.Evolution;
import bourse.commun.OrdreEnAttente;
import bourse.commun.Sens;
import bourse.commun.TypeOrdre;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.server.UnicastRemoteObject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Ordres à cours limité et stop, évolution de la valeur du compte")
class OrdresConditionnelsTest {

    private Marche marche;
    private Banque banque;
    private Client client;
    private String jeton;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(60_000, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.01, 1_000_000));
        banque = new Banque("BanqueTest", marche, 0.002, 1.5);
        client = banque.ouvrirCompte("alice", "Alice", "secret", 100_000);
        jeton = banque.connecter("alice", "secret");
    }

    @AfterEach
    void nettoyer() throws Exception {
        marche.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    private double cours() {
        return marche.titre("NEXA").getCours();
    }

    /** Déplace le cours de {@code pourcent} %, comme le ferait un gros ordre. */
    private void pousser(double pourcent) {
        Titre t = marche.titre("NEXA");
        synchronized (t) {
            t.appliquerImpact(pourcent / 100);
        }
    }

    @Test
    @DisplayName("Un achat à cours limité attend, puis s'exécute quand le cours descend sous la limite")
    void achatLimite() throws Exception {
        pousser(5);
        OrdreEnAttente o = banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 10, TypeOrdre.LIMITE, 100);
        banque.verifierOrdres();
        assertEquals(1, banque.consulterCompte(jeton).ordres().size(), "cours ~105 : pas encore");
        pousser(-6);
        assertTrue(cours() < 100);
        banque.verifierOrdres();
        EtatCompte e = banque.consulterCompte(jeton);
        assertTrue(e.ordres().isEmpty());
        assertEquals(10, e.portefeuilles().get(0).positions().get(0).quantite());
        assertTrue(banque.historique(jeton).stream().anyMatch(op -> op.libelle().startsWith("[Limite #" + o.id() + "]")));
        double prix = banque.historique(jeton).stream().filter(op -> op.libelle().contains("#" + o.id()))
                .findFirst().orElseThrow().montant();
        assertTrue(-prix <= 10 * 100 + 1.5 + 1e-9, "jamais plus cher que la limite (+ frais)");
    }

    @Test
    @DisplayName("Un stop-loss vend dès que le cours passe sous le seuil")
    void stopLoss() throws Exception {
        banque.acheter(jeton, null, "NEXA", 50);
        banque.placerOrdre(jeton, null, "NEXA", Sens.VENTE, 50, TypeOrdre.STOP, 97);
        banque.verifierOrdres();
        assertEquals(1, banque.consulterCompte(jeton).ordres().size());
        pousser(-4); // ~96
        banque.verifierOrdres();
        EtatCompte e = banque.consulterCompte(jeton);
        assertTrue(e.ordres().isEmpty());
        assertTrue(e.portefeuilles().get(0).positions().isEmpty(), "position soldée");
    }

    @Test
    @DisplayName("Un ordre en attente s'annule ; une seconde annulation est refusée")
    void annulation() throws Exception {
        OrdreEnAttente o = banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 10, TypeOrdre.LIMITE, 50);
        banque.annulerOrdre(jeton, o.id());
        assertTrue(banque.consulterCompte(jeton).ordres().isEmpty());
        assertThrows(BourseException.class, () -> banque.annulerOrdre(jeton, o.id()));
        assertTrue(banque.historique(jeton).stream().anyMatch(op -> op.libelle().startsWith("Ordre #" + o.id() + " annulé")));
    }

    @Test
    @DisplayName("Déclenché sans les fonds nécessaires, l'ordre est annulé avec une trace dans l'historique")
    void declencheSansFonds() throws Exception {
        OrdreEnAttente o = banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 900, TypeOrdre.STOP, 101);
        banque.retirer(jeton, 99_000);
        pousser(2);
        banque.verifierOrdres();
        assertTrue(banque.consulterCompte(jeton).ordres().isEmpty());
        assertTrue(banque.historique(jeton).stream()
                .anyMatch(op -> op.libelle().startsWith("Ordre #" + o.id() + " annulé : Fonds insuffisants")));
    }

    @Test
    @DisplayName("Placement refusé : vente sans titres, prix invalide, portefeuille inconnu, quantité nulle")
    void placementsRefuses() {
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, null, "NEXA", Sens.VENTE, 1, TypeOrdre.STOP, 90));
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 1, TypeOrdre.LIMITE, Double.NaN));
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 1, TypeOrdre.LIMITE, -3));
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, "Inconnu", "NEXA", Sens.ACHAT, 1, TypeOrdre.LIMITE, 90));
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 0, TypeOrdre.LIMITE, 90));
        assertThrows(BourseException.class, () -> banque.placerOrdre(jeton, null, "ZZZZ", Sens.ACHAT, 1, TypeOrdre.LIMITE, 90));
    }

    @Test
    @DisplayName("L'évolution de la valeur du compte suit les cours")
    void evolution() throws Exception {
        banque.acheter(jeton, null, "NEXA", 500);
        banque.echantillonner(1_000);
        pousser(10);
        banque.echantillonner(2_000);
        Evolution ev = banque.evolution(jeton); // (le flux en direct peut aussi avoir ajouté un point)
        int n = ev.taille();
        assertTrue(n >= 2);
        assertEquals(1_000, ev.instants()[n - 2]);
        assertTrue(ev.valeurs()[n - 1] > ev.valeurs()[n - 2], "le compte s'est apprécié avec la hausse");
        synchronized (client) {
            for (int i = 0; i < Compte.EVOLUTION_MAX + 50; i++) {
                client.echantillonner(10_000 + i, i);
            }
        }
        assertEquals(Compte.EVOLUTION_MAX, banque.evolution(jeton).taille(), "fenêtre glissante");
    }
}
