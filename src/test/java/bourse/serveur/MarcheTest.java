package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.PositionInfo;
import bourse.commun.Sens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Marché, banques et comptes")
class MarcheTest {

    private static final double EPS = 1e-6;

    private Marche marche;
    private Banque banque;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(60_000, 60); // cotation non démarrée : cours stables
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.01, 1_000_000));
        marche.ajouterTitre(new Obligation("ET10", "État 10 ans", 1000, 0.04, 10, 0.04, 100_000));
        banque = new Banque("BanqueTest", marche, 0.002, 1.5);
    }

    @AfterEach
    void nettoyer() throws Exception {
        marche.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    private static PositionInfo position(EtatCompte e, String code) {
        return e.portefeuilles().stream().flatMap(p -> p.positions().stream())
                .filter(p -> p.code().equals(code)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Un achat débite le montant et les frais, et crée la position au bon prix de revient")
    void achat() throws Exception {
        Client c = banque.ouvrirCompte("alice", "Alice", "secret", 10_000);
        ExecutionOrdre e = banque.ordre(c, null, "NEXA", Sens.ACHAT, 10);

        long brut = Math.round(e.prixUnitaire() * 100) * 10; // centimes
        long frais = Math.max(150, Math.round(brut * 0.002));
        assertEquals(frais / 100.0, e.frais(), EPS);
        EtatCompte etat = c.etat(marche, "BanqueTest");
        assertEquals((1_000_000 - brut - frais) / 100.0, etat.liquidites(), EPS);
        PositionInfo p = position(etat, "NEXA");
        assertEquals(10, p.quantite());
        assertEquals((brut + frais) / 100.0 / 10, p.prixRevient(), EPS);
    }

    @Test
    @DisplayName("Vendre plus de titres que détenus est refusé")
    void venteADecouvert() throws Exception {
        Client c = banque.ouvrirCompte("bob", "Bob", "secret", 10_000);
        banque.ordre(c, null, "NEXA", Sens.ACHAT, 5);
        BourseException ex = assertThrows(BourseException.class, () -> banque.ordre(c, null, "NEXA", Sens.VENTE, 6));
        assertTrue(ex.getMessage().contains("Titres insuffisants"));
    }

    @Test
    @DisplayName("Un achat sans provision suffisante est refusé, sans débit")
    void provisionInsuffisante() throws Exception {
        Client c = banque.ouvrirCompte("claire", "Claire", "secret", 500);
        assertThrows(BourseException.class, () -> banque.ordre(c, null, "NEXA", Sens.ACHAT, 10));
        assertEquals(500, c.liquidites() / 100.0, EPS);
    }

    @Test
    @DisplayName("Une vente solde la position et crédite le produit net des frais")
    void venteTotale() throws Exception {
        Client c = banque.ouvrirCompte("dan", "Dan", "secret", 10_000);
        banque.ordre(c, null, "NEXA", Sens.ACHAT, 20);
        double avant = c.liquidites() / 100.0;
        ExecutionOrdre e = banque.ordre(c, null, "NEXA", Sens.VENTE, 20);
        assertEquals(avant + e.montantNet(), c.liquidites() / 100.0, EPS);
        assertTrue(c.etat(marche, "BanqueTest").portefeuilles().get(0).positions().isEmpty());
    }

    @Test
    @DisplayName("Les coupons sont versés au prorata des obligations détenues, tous portefeuilles confondus")
    void coupons() throws Exception {
        Client c = banque.ouvrirCompte("eve", "Eve", "secret", 100_000);
        synchronized (c) {
            c.creerPortefeuille("PEA");
        }
        banque.ordre(c, null, "ET10", Sens.ACHAT, 3);
        banque.ordre(c, "PEA", "ET10", Sens.ACHAT, 2);
        double avant = c.liquidites() / 100.0;
        banque.couponDetache((Obligation) marche.titre("ET10"));
        assertEquals(avant + 5 * 40, c.liquidites() / 100.0, EPS);
    }

    @Test
    @DisplayName("Connexion : mauvais mot de passe refusé, session valide sinon")
    void connexion() throws Exception {
        banque.ouvrirCompte("fred", "Fred", "bon-mot-de-passe", 1_000);
        assertThrows(BourseException.class, () -> banque.connecter("fred", "mauvais"));
        String jeton = banque.connecter("fred", "bon-mot-de-passe");
        assertEquals(1_000, banque.consulterCompte(jeton).liquidites(), EPS);
        banque.deconnecter(jeton);
        assertThrows(BourseException.class, () -> banque.consulterCompte(jeton));
    }

    @Test
    @DisplayName("Un ordre de gros porteur déplace le cours vu par tous les clients")
    void grosPorteurInfluenceLesClients() throws Exception {
        Client c = banque.ouvrirCompte("gina", "Gina", "secret", 100_000);
        banque.ordre(c, null, "NEXA", Sens.ACHAT, 100);
        double valeurAvant = c.etat(marche, "BanqueTest").valeurTitres();

        String jeton = marche.connecterGrosPorteur("Fonds", "fonds-secret", 50_000_000);
        ExecutionOrdre e = marche.ordreGrosPorteur(jeton, "NEXA", Sens.ACHAT, 250_000); // impact 5 %
        assertEquals(5, e.impactPourcent(), 1e-6);
        double valeurApres = c.etat(marche, "BanqueTest").valeurTitres();
        assertEquals(valeurAvant * 1.05, valeurApres, 1e-3);
    }

    @Test
    @DisplayName("Des achats concurrents ne rendent jamais les liquidités négatives")
    void concurrence() throws Exception {
        Client c = banque.ouvrirCompte("hugo", "Hugo", "secret", 50_000);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch depart = new CountDownLatch(1);
        List<Exception> refus = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            pool.execute(() -> {
                try {
                    depart.await();
                    banque.ordre(c, null, "NEXA", Sens.ACHAT, 5);
                } catch (BourseException e) {
                    synchronized (refus) {
                        refus.add(e);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        depart.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        EtatCompte etat = c.etat(marche, "BanqueTest");
        assertTrue(etat.liquidites() >= 0, "liquidités négatives : " + etat.liquidites());
        assertTrue(!refus.isEmpty(), "le budget devait finir par être épuisé");
        long achetes = position(etat, "NEXA").quantite();
        assertEquals(achetes, (400 - refus.size()) * 5L, "chaque ordre accepté doit être comptabilisé une fois");
    }
}
