package bourse.serveur;

import bourse.commun.InfluenceInfo;
import bourse.commun.Sens;
import bourse.espace.EspaceTuples;
import bourse.espace.entrees.DemandeMiseAJour;
import bourse.porteur.ActiviteGrosPorteur;
import bourse.porteur.strategie.Contexte;
import bourse.porteur.strategie.Decision;
import bourse.porteur.strategie.Strategie;
import bourse.porteur.strategie.Strategies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Cotation coordonnée par l'espace : horloge, gestionnaires de valeur, de banque et gros porteurs")
class CotationEspaceTest {

    private Marche marche;
    private EspaceTuples espace;
    private Banque banque;
    private ActiviteGrosPorteur robot;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(80, Calendrier.JOURS_PAR_AN);
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.002, 200_000));
        marche.ajouterTitre(new Obligation("ET10", "État 10 ans", 1000, 0.03, 10, 0.03, 50_000));
        espace = new EspaceTuples();
        marche.utiliserEspace(espace);
        banque = new Banque("Alpha", marche, 0.002, 1.5);
    }

    @AfterEach
    void nettoyer() throws Exception {
        if (robot != null) {
            robot.arreter();
        }
        banque.arreter();
        marche.arreter();
        espace.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    private static void attendre(BooleanSupplier condition, String quoi) throws InterruptedException {
        long fin = System.currentTimeMillis() + 15_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > fin) {
                throw new AssertionError("Délai dépassé : " + quoi);
            }
            Thread.sleep(20);
        }
    }

    @Test
    @DisplayName("Chaque jour, les titres sont cotés par les activités qui échangent par l'espace")
    void cotation() throws Exception {
        marche.demarrer();
        banque.demarrerGestionnaire(espace);
        attendre(() -> marche.pas() >= 6, "6 jours de bourse");
        for (Titre t : marche.titres()) {
            assertTrue(t.historiqueParPas().length >= 5, t.getCode() + " : un cours par jour");
        }
        // Les demandes de mise à jour sont consommées au fil de l'eau par le gestionnaire de banque.
        assertTrue(espace.lireTout(new DemandeMiseAJour(), 1_000).size() <= 2 * marche.titres().size());
        assertTrue(espace.taille() < 50, "l'espace ne s'encombre pas : " + espace.contenu());
    }

    @Test
    @DisplayName("Un gros porteur automatique passe ses ordres par l'espace et son influence est publiée")
    void grosPorteur() throws Exception {
        Strategie acheteur = new Strategie() {
            @Override
            public String nom() {
                return "Acheteur de test";
            }

            @Override
            public String description() {
                return "Achète 2 000 NEXA à chaque tour";
            }

            @Override
            public List<Decision> decider(Contexte contexte) {
                return List.of(new Decision("NEXA", Sens.ACHAT, 2_000, "test"));
            }
        };
        robot = new ActiviteGrosPorteur("Robot test", acheteur, espace, marche,
                () -> marche.ouvrirSessionRobot("Robot test", 5_000_000), 50);
        marche.demarrer();
        banque.demarrerGestionnaire(espace);
        double avant = marche.titre("NEXA").getCours();
        robot.demarrer(true);
        attendre(() -> robot.info().ordres() >= 2, "deux ordres exécutés");
        List<InfluenceInfo> influences = marche.influences();
        assertFalse(influences.isEmpty());
        InfluenceInfo i = influences.get(influences.size() - 1);
        assertEquals("Robot test", i.porteur());
        assertEquals("NEXA", i.code());
        assertTrue(i.coursApres() > i.coursAvant(), "un achat massif fait monter le cours");
        assertTrue(marche.titre("NEXA").getCours() > avant * 0.98);

        robot.activer(false);
        int ordres = robot.info().ordres();
        Thread.sleep(300);
        assertTrue(robot.info().ordres() <= ordres + 1, "robot suspendu");
    }

    @Test
    @DisplayName("Stratégies : registre extensible, chaque gros porteur a sa propre instance")
    void strategies() {
        assertTrue(Strategies.liste().size() >= 4);
        Strategie a = Strategies.creer("Contrarien");
        Strategie b = Strategies.creer("Contrarien");
        assertTrue(a != b);
        Contexte ctx = new Contexte(marche.listerTitres(), marche.historiques(),
                new bourse.commun.EtatCompte("T", "Marché", 1_000_000, List.of(), List.of()), new Random(1));
        for (var info : Strategies.liste()) {
            Strategies.creer(info.nom()).decider(ctx); // aucune ne plante sur un marché sans historique
        }
    }
}
