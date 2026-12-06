package bourse.serveur;

import bourse.commun.BanqueService;
import bourse.commun.EtatCompte;
import bourse.commun.ObservateurCompte;
import bourse.commun.Sens;
import bourse.commun.TypeOrdre;
import bourse.reseau.Reseau;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("RMI de bout en bout avec le filtre de désérialisation installé")
class RmiFiltreTest {

    @Test
    @DisplayName("Registre, appels, exceptions et rappels passent le filtre : rien d'utile n'est bloqué")
    void allerRetour() throws Exception {
        Reseau.filtrerDeserialisation();
        assertNotNull(java.io.ObjectInputFilter.Config.getSerialFilter());

        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        Registry registre = LocateRegistry.createRegistry(port);
        Marche marche = new Marche(150, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.01, 1_000_000));
        Banque banque = new Banque("BanqueRmi", marche, 0.002, 1.5);
        banque.ouvrirCompte("alice", "Alice", "secret", 10_000);
        ObservateurCompte observateur = null;
        try {
            registre.rebind(BanqueService.PREFIXE_REGISTRE + banque.getNom(), banque);
            marche.demarrer();

            BanqueService b = (BanqueService) LocateRegistry.getRegistry("127.0.0.1", port)
                    .lookup(BanqueService.PREFIXE_REGISTRE + "BanqueRmi");
            assertEquals(1, b.cours().size());
            String jeton = b.connecter("alice", "secret");
            assertEquals("Alice", b.consulterCompte(jeton).titulaire());
            assertEquals(5, b.acheter(jeton, null, "NEXA", 5).quantite());
            b.placerOrdre(jeton, null, "NEXA", Sens.ACHAT, 1, TypeOrdre.LIMITE, 1);
            assertTrue(b.evolution(jeton).taille() >= 0);
            assertTrue(b.historique(jeton).size() >= 2);
            // Une exception métier traverse aussi le filtre.
            bourse.commun.BourseException refus = org.junit.jupiter.api.Assertions.assertThrows(
                    bourse.commun.BourseException.class, () -> b.connecter("alice", "faux"));
            assertTrue(refus.getMessage().contains("incorrect"), refus.getMessage());

            CountDownLatch recu = new CountDownLatch(1);
            AtomicReference<EtatCompte> etat = new AtomicReference<>();
            observateur = new ObservateurCompte() {
                @Override
                public void compteMisAJour(EtatCompte e) {
                    etat.set(e);
                    recu.countDown();
                }

                @Override
                public void messageRecu(bourse.commun.MessageClient m) {
                    // pas utilisé ici
                }
            };
            b.abonner(jeton, (ObservateurCompte) UnicastRemoteObject.exportObject(observateur, 0));
            assertTrue(recu.await(5, TimeUnit.SECONDS), "rappel reçu malgré le filtre");
            assertEquals(1, etat.get().ordres().size());
        } finally {
            marche.arreter();
            if (observateur != null) {
                UnicastRemoteObject.unexportObject(observateur, true);
            }
            UnicastRemoteObject.unexportObject(banque, true);
            UnicastRemoteObject.unexportObject(marche, true);
            UnicastRemoteObject.unexportObject(registre, true);
        }
    }
}
