package bourse.espace;

import bourse.espace.entrees.DemandeMiseAJour;
import bourse.espace.entrees.Top;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Espace de tuples (API JavaSpaces maison)")
class EspaceTuplesTest {

    private final AtomicLong maintenant = new AtomicLong(1_000_000);
    private EspaceTuples espace;

    private EspaceTuples espace() throws Exception {
        espace = new EspaceTuples(0, maintenant::get);
        return espace;
    }

    @AfterEach
    void arreter() {
        if (espace != null) {
            espace.arreter();
        }
    }

    /** Entrée à champ primitif : interdite (un gabarit ne pourrait pas l'ignorer). */
    public static class Primitive implements Entree {
        @Serial
        private static final long serialVersionUID = 1L;
        public int valeur;
    }

    @Test
    @DisplayName("Un gabarit retrouve les entrées par champ, null servant de joker")
    void gabarit() throws Exception {
        EspaceTuples e = espace();
        e.ecrire(new DemandeMiseAJour("BanqueAlpha", "NEXA", 3, 101.0, "f"), EspaceService.POUR_TOUJOURS);
        e.ecrire(new DemandeMiseAJour("CreditNord", "NEXA", 3, 102.0, "f"), EspaceService.POUR_TOUJOURS);
        e.ecrire(new DemandeMiseAJour("CreditNord", "BORE", 4, 50.0, "f"), EspaceService.POUR_TOUJOURS);

        assertEquals(102.0, e.lireSiPresent(DemandeMiseAJour.pour("CreditNord", 3)).reference);
        assertEquals(3, e.lireTout(new DemandeMiseAJour(), 10).size(), "gabarit vide : tout correspond");
        assertEquals(1, e.lireTout(DemandeMiseAJour.pour("CreditNord", 3), 10).size());
        assertNull(e.lireSiPresent(DemandeMiseAJour.pour("BanqueAlpha", 4)));
        assertEquals(3, e.taille(), "lire ne retire rien");
    }

    @Test
    @DisplayName("prendre retire l'entrée : deux preneurs ne reçoivent jamais la même")
    void prendre() throws Exception {
        EspaceTuples e = espace();
        e.ecrire(new Top(1, 0), EspaceService.POUR_TOUJOURS);
        assertNotNull(e.prendreSiPresent(new Top()));
        assertNull(e.prendreSiPresent(new Top()));
        assertEquals(0, e.taille());

        for (long p = 0; p < 5; p++) {
            e.ecrire(new Top(p, 0), EspaceService.POUR_TOUJOURS);
        }
        List<Top> tous = e.prendreTout(new Top(), 3);
        assertEquals(3, tous.size());
        assertEquals(2, e.taille());
    }

    @Test
    @DisplayName("L'espace stocke une copie : modifier l'objet après écriture ne change rien")
    void copie() throws Exception {
        EspaceTuples e = espace();
        Top t = new Top(7, 0);
        e.ecrire(t, EspaceService.POUR_TOUJOURS);
        t.pas = 99L;
        assertEquals(7L, e.lireSiPresent(new Top()).pas);
        assertNull(e.lireSiPresent(new Top(99L)));
    }

    @Test
    @DisplayName("prendre bloquant attend l'écriture d'une entrée correspondante")
    void attente() throws Exception {
        EspaceTuples e = espace();
        CompletableFuture<Top> pris = CompletableFuture.supplyAsync(() -> {
            try {
                return e.prendre(new Top(42L), 5_000);
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
        });
        Thread.sleep(100);
        assertFalse(pris.isDone());
        e.ecrire(new Top(41, 0), EspaceService.POUR_TOUJOURS); // ne correspond pas
        e.ecrire(new Top(42, 0), EspaceService.POUR_TOUJOURS);
        assertEquals(42L, pris.get(5, TimeUnit.SECONDS).pas);
        assertEquals(1, e.taille());
        assertNull(e.prendre(new Top(42L), 50), "délai écoulé : null");
    }

    @Test
    @DisplayName("Une entrée disparaît à l'échéance de son bail ; renouveler la prolonge, annuler la retire")
    void baux() throws Exception {
        EspaceTuples e = espace();
        Bail court = e.ecrire(new Top(1, 0), 1_000);
        Bail renouvele = e.ecrire(new Top(2, 0), 1_000);
        Bail annule = e.ecrire(new Top(3, 0), EspaceService.POUR_TOUJOURS);
        assertTrue(e.renouveler(renouvele.id(), 10_000));
        assertTrue(e.annuler(annule.id()));
        maintenant.addAndGet(1_500);

        assertNull(e.lireSiPresent(new Top(1L)), "bail échu");
        assertNotNull(e.lireSiPresent(new Top(2L)), "bail renouvelé");
        assertNull(e.lireSiPresent(new Top(3L)), "bail annulé");
        assertFalse(e.renouveler(court.id(), 1_000), "trop tard pour renouveler");
        assertThrows(IllegalArgumentException.class, () -> e.ecrire(new Top(4, 0), 0));
    }

    @Test
    @DisplayName("notifier prévient l'écouteur des seules écritures qui correspondent au gabarit")
    void notification() throws Exception {
        EspaceTuples e = espace();
        List<Long> recus = new CopyOnWriteArrayList<>();
        e.notifier(DemandeMiseAJour.pour("BanqueAlpha", 5), (inscription, sequence, entree) ->
                recus.add(((DemandeMiseAJour) entree).pas), EspaceService.POUR_TOUJOURS);
        e.ecrire(new DemandeMiseAJour("CreditNord", "NEXA", 5, 1.0, "f"), EspaceService.POUR_TOUJOURS);
        e.ecrire(new DemandeMiseAJour("BanqueAlpha", "NEXA", 5, 1.0, "f"), EspaceService.POUR_TOUJOURS);
        e.ecrire(new Top(5, 0), EspaceService.POUR_TOUJOURS);
        long fin = System.currentTimeMillis() + 5_000;
        while (recus.isEmpty() && System.currentTimeMillis() < fin) {
            Thread.sleep(10);
        }
        Thread.sleep(100);
        assertEquals(List.of(5L), recus);
    }

    @Test
    @DisplayName("Champs primitifs refusés, contenu résumé par type d'entrée")
    void controles() throws Exception {
        EspaceTuples e = espace();
        assertThrows(IllegalArgumentException.class, () -> e.ecrire(new Primitive(), 1_000));
        e.ecrire(new Top(1, 0), 1_000);
        e.ecrire(new Top(2, 0), 1_000);
        e.ecrire(new DemandeMiseAJour("B", "X", 1, 1.0, "f"), 1_000);
        assertEquals(2, e.contenu().get("Top"));
        assertEquals(1, e.contenu().get("DemandeMiseAJour"));
    }
}
