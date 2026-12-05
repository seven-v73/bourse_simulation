package bourse.serveur;

import bourse.commun.Sens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Modèle de prix et impact de marché")
class TitreTest {

    private static final double EPS = 1e-9;

    @Test
    @DisplayName("Un achat fait monter le cours proportionnellement à la quantité / liquidité")
    void impactProportionnel() throws Exception {
        Action a = new Action("TEST", "Test", 100, 0.01, 100_000);
        double[] r = a.executer(Sens.ACHAT, 10_000, Double.MAX_VALUE);
        // impact = 0,2 × 10 000 / 100 000 = 2 %
        assertEquals(100, r[1], EPS);
        assertEquals(102, r[2], EPS);
        assertEquals(102, a.getCours(), EPS);
    }

    @Test
    @DisplayName("Le prix d'exécution est la moyenne des cours avant et après l'ordre")
    void prixMoyen() throws Exception {
        Action a = new Action("TEST", "Test", 100, 0.01, 100_000);
        double[] r = a.executer(Sens.VENTE, 25_000, Double.MAX_VALUE);
        assertEquals(95, r[2], EPS);
        assertEquals((r[1] + r[2]) / 2, r[0], EPS);
    }

    @Test
    @DisplayName("L'impact d'un ordre est plafonné à 15 %")
    void impactPlafonne() throws Exception {
        Action a = new Action("TEST", "Test", 100, 0.01, 1_000);
        a.executer(Sens.ACHAT, 1_000_000, Double.MAX_VALUE);
        assertEquals(115, a.getCours(), EPS);
    }

    @Test
    @DisplayName("Un achat au-delà du budget est refusé sans toucher au cours")
    void budgetInsuffisant() {
        Action a = new Action("TEST", "Test", 100, 0.01, 100_000);
        assertThrows(Titre.ExecutionRefusee.class, () -> a.executer(Sens.ACHAT, 100, 5_000));
        assertEquals(100, a.getCours(), EPS);
    }

    @Test
    @DisplayName("Une quantité nulle ou négative est refusée")
    void quantiteInvalide() {
        Action a = new Action("TEST", "Test", 100, 0.01, 100_000);
        assertThrows(Titre.ExecutionRefusee.class, () -> a.executer(Sens.ACHAT, 0, Double.MAX_VALUE));
        assertThrows(Titre.ExecutionRefusee.class, () -> a.executer(Sens.VENTE, -5, Double.MAX_VALUE));
    }

    @Test
    @DisplayName("Une obligation dont le rendement égale le coupon cote au pair")
    void obligationAuPair() {
        Obligation o = new Obligation("OBL", "Test", 1000, 0.04, 10, 0.04, 10_000);
        assertEquals(1000, o.getCours(), 1e-6);
    }

    @Test
    @DisplayName("Le prix d'une obligation baisse quand le rendement exigé monte")
    void obligationSousLePair() {
        Obligation o = new Obligation("OBL", "Test", 1000, 0.03, 10, 0.05, 10_000);
        assertTrue(o.getCours() < 1000);
        // Valeur actuarielle attendue : 30 × (1 − 1,05^−10) / 0,05 + 1000 × 1,05^−10
        double attendu = 30 * (1 - Math.pow(1.05, -10)) / 0.05 + 1000 * Math.pow(1.05, -10);
        assertEquals(attendu, o.getCours(), 1e-6);
    }

    @Test
    @DisplayName("Un gros achat d'obligations fait monter le prix exactement de l'impact prévu")
    void obligationImpact() throws Exception {
        Obligation o = new Obligation("OBL", "Test", 1000, 0.04, 10, 0.04, 10_000);
        o.executer(Sens.ACHAT, 1_000, Double.MAX_VALUE); // impact 2 %
        assertEquals(1020, o.getCours(), 1e-6);
        assertTrue(o.details().contains("rendement 3."), "le rendement doit passer sous 4 %");
    }

    @Test
    @DisplayName("L'historique conserve les cours dans l'ordre, sur 300 points au plus")
    void historique() throws Exception {
        Action a = new Action("TEST", "Test", 100, 0.01, 100_000);
        a.executer(Sens.ACHAT, 5_000, Double.MAX_VALUE);
        a.executer(Sens.ACHAT, 5_000, Double.MAX_VALUE);
        assertArrayEquals(new double[]{101, 102.01}, a.historique(), 1e-9);
        Random alea = new Random(42);
        for (int i = 0; i < 500; i++) {
            a.pasDeCotation(alea);
        }
        assertEquals(300, a.historique().length);
        assertEquals(a.getCours(), a.historique()[299], EPS);
    }
}
