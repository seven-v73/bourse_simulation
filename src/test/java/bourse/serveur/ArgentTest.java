package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.Operation;
import bourse.commun.Sens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.server.UnicastRemoteObject;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Argent : montants exacts au centime, saisies invalides refusées")
class ArgentTest {

    private Marche marche;
    private Banque banque;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(60_000, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa", 133.337, 0.01, 1_000_000));
        marche.ajouterTitre(new Obligation("ET10", "État", 1000, 0.0275, 10, 0.031, 40_000));
        banque = new Banque("BanqueTest", marche, 0.0035, 1.0);
    }

    @AfterEach
    void nettoyer() throws Exception {
        marche.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    @Test
    @DisplayName("Après 2 000 opérations, le solde est exactement la somme de l'historique, au centime")
    void aucuneDerive() throws Exception {
        Client c = banque.ouvrirCompte("alice", "Alice", "secret", 1_000_000);
        String j = banque.connecter("alice", "secret");
        Random alea = new Random(7);
        for (int i = 0; i < 2_000; i++) {
            switch (alea.nextInt(5)) {
                case 0 -> banque.deposer(j, alea.nextInt(100_000) / 100.0 + 0.01);
                case 1 -> {
                    try {
                        banque.retirer(j, alea.nextInt(5_000) / 100.0 + 0.01);
                    } catch (BourseException ignored) {
                        // solde insuffisant : sans effet
                    }
                }
                case 2 -> banque.acheter(j, null, alea.nextBoolean() ? "NEXA" : "ET10", 1 + alea.nextInt(7));
                case 3 -> {
                    try {
                        banque.vendre(j, null, alea.nextBoolean() ? "NEXA" : "ET10", 1 + alea.nextInt(5));
                    } catch (BourseException ignored) {
                        // pas assez de titres
                    }
                }
                default -> banque.couponDetache((Obligation) marche.titre("ET10"));
            }
        }
        long somme = 0;
        for (Operation o : banque.historique(j)) {
            long centimes = Math.round(o.montant() * 100);
            assertEquals(o.montant(), centimes / 100.0, 0, "chaque opération est au centime : " + o);
            somme += centimes;
        }
        synchronized (c) {
            assertEquals(somme, c.liquidites());
        }
        assertEquals(somme / 100.0, banque.consulterCompte(j).liquidites(), 0);
    }

    @Test
    @DisplayName("Dépôts et retraits : NaN, infini, négatif, nul ou démesuré sont refusés sans effet")
    void saisiesInvalides() throws Exception {
        Client c = banque.ouvrirCompte("bob", "Bob", "secret", 100);
        String j = banque.connecter("bob", "secret");
        for (double m : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -5, 0, 0.001, 1e12}) {
            assertThrows(BourseException.class, () -> banque.deposer(j, m), "dépôt " + m);
            assertThrows(BourseException.class, () -> banque.retirer(j, m), "retrait " + m);
        }
        synchronized (c) {
            assertEquals(100_00, c.liquidites());
        }
        banque.deposer(j, 0.1 + 0.2); // 0,30 € exactement, pas 0,30000000000000004
        synchronized (c) {
            assertEquals(100_30, c.liquidites());
        }
    }

    @Test
    @DisplayName("Un achat qui dépasserait le solde d'un centime est refusé, et le cours ne bouge pas")
    void achatAuCentimePres() throws Exception {
        Client c = banque.ouvrirCompte("claire", "Claire", "secret", 0);
        double prix = Centimes.arrondi(marche.titre("NEXA").prixExecutionPrevu(Sens.ACHAT, 10));
        long brut = Math.round(prix * 100) * 10;
        long frais = Math.max(100, Math.round(brut * 0.0035));
        synchronized (c) {
            c.crediter(brut + frais - 1, "Dépôt");
        }
        double cours = marche.titre("NEXA").getCours();
        assertThrows(BourseException.class, () -> banque.ordre(c, null, "NEXA", Sens.ACHAT, 10));
        assertEquals(cours, marche.titre("NEXA").getCours(), 0, "un ordre refusé ne déplace pas le cours");
        synchronized (c) {
            c.crediter(1, "Dépôt");
        }
        banque.ordre(c, null, "NEXA", Sens.ACHAT, 10);
        synchronized (c) {
            assertEquals(0, c.liquidites(), "solde exactement épuisé");
        }
    }

    @Test
    @DisplayName("Quantités absurdes refusées (pas de dépassement de capacité)")
    void quantites() throws Exception {
        Client c = banque.ouvrirCompte("dan", "Dan", "secret", 1_000);
        BourseException e = assertThrows(BourseException.class, () -> banque.ordre(c, null, "NEXA", Sens.ACHAT, Long.MAX_VALUE));
        assertTrue(e.getMessage().contains("quantité"));
        assertThrows(BourseException.class, () -> banque.ordre(c, null, "NEXA", Sens.VENTE, -1));
    }
}
