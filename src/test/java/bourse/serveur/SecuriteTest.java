package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.SessionExpiree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Sécurité : mots de passe, sessions, essais limités, gros porteurs protégés")
class SecuriteTest {

    private Marche marche;
    private Banque banque;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(60_000, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.01, 1_000_000));
        banque = new Banque("BanqueTest", marche, 0.002, 1.5);
    }

    @AfterEach
    void nettoyer() throws Exception {
        marche.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    // ------------------------------------------------------------------ mots de passe

    @Test
    @DisplayName("PBKDF2 : le bon mot de passe est reconnu, un autre non, et deux sels diffèrent")
    void pbkdf2() {
        MotDePasse.Empreinte a = MotDePasse.creer("correct horse");
        MotDePasse.Empreinte b = MotDePasse.creer("correct horse");
        assertTrue(a.verifier("correct horse"));
        assertFalse(a.verifier("correct horsE"));
        assertFalse(a.verifier(null));
        assertEquals(MotDePasse.ITERATIONS, a.iterations());
        assertFalse(java.util.Arrays.equals(a.sel(), b.sel()), "chaque empreinte a son propre sel");
        assertFalse(a.toString().contains(java.util.HexFormat.of().formatHex(a.hash())), "le hash ne fuit pas dans les journaux");
    }

    @Test
    @DisplayName("Une ancienne empreinte SHA-256 est acceptée puis renforcée en PBKDF2 à la connexion")
    void migrationAncienneEmpreinte() throws Exception {
        byte[] sel = new byte[16];
        new java.security.SecureRandom().nextBytes(sel);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(sel);
        byte[] ancien = md.digest("vieux-mdp".getBytes(StandardCharsets.UTF_8));
        Client c = new Client("ancien", "Ancien", new MotDePasse.Empreinte(sel, ancien, 0));
        banque.ajouterClientRestaure(c);

        assertThrows(BourseException.class, () -> banque.connecter("ancien", "faux"));
        assertNotNull(banque.connecter("ancien", "vieux-mdp"));
        synchronized (c) {
            assertEquals(MotDePasse.ITERATIONS, c.acces().iterations(), "empreinte renforcée");
        }
        assertNotNull(banque.connecter("ancien", "vieux-mdp"), "toujours le même mot de passe");
    }

    @Test
    @DisplayName("Un nouveau compte exige un mot de passe d'au moins 6 caractères")
    void robustesse() {
        BourseException e = assertThrows(BourseException.class, () -> banque.inscrire("zoe", "Zoé", "12345"));
        assertTrue(e.getMessage().contains("6 caractères"));
    }

    // ------------------------------------------------------------------ sessions

    @Test
    @DisplayName("Une session expire après l'inactivité, se prolonge à l'usage, et a une durée maximale")
    void expirationDesSessions() throws Exception {
        AtomicLong horloge = new AtomicLong(0);
        Sessions<String> s = new Sessions<>(Duration.ofMinutes(30), Duration.ofHours(24), horloge::get);
        String j = s.ouvrir("alice");
        horloge.set(Duration.ofMinutes(29).toMillis());
        assertEquals("alice", s.valider(j)); // prolongée jusqu'à 59 min
        horloge.set(Duration.ofMinutes(58).toMillis());
        assertEquals("alice", s.consulter(j));
        horloge.set(Duration.ofMinutes(60).toMillis());
        assertThrows(SessionExpiree.class, () -> s.valider(j));

        String k = s.ouvrir("bob");
        for (int h = 1; h <= 25; h++) { // utilisée sans cesse, mais 24 h au plus
            horloge.addAndGet(Duration.ofMinutes(20).toMillis());
            s.toucher(k);
            horloge.addAndGet(Duration.ofMinutes(40).toMillis());
            s.toucher(k);
        }
        assertNull(s.consulter(k));
    }

    @Test
    @DisplayName("Les jetons sont longs (256 bits) et tous différents")
    void jetons() {
        Sessions<Integer> s = new Sessions<>();
        Set<String> vus = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String j = s.ouvrir(i);
            assertEquals(43, j.length());
            assertTrue(vus.add(j));
        }
    }

    @Test
    @DisplayName("Une session fermée ou inconnue lève SessionExpiree")
    void sessionFermee() throws Exception {
        banque.ouvrirCompte("fred", "Fred", "secret", 1_000);
        String j = banque.connecter("fred", "secret");
        banque.deconnecter(j);
        assertThrows(SessionExpiree.class, () -> banque.consulterCompte(j));
        assertThrows(SessionExpiree.class, () -> banque.consulterCompte("inventé"));
        assertThrows(SessionExpiree.class, () -> banque.consulterCompte(null));
    }

    // ------------------------------------------------------------------ essais limités

    @Test
    @DisplayName("Après 5 mauvais mots de passe, l'identifiant est bloqué (même avec le bon)")
    void blocageApresEchecs() throws Exception {
        banque.ouvrirCompte("gina", "Gina", "secret", 1_000);
        for (int i = 0; i < 5; i++) {
            BourseException e = assertThrows(BourseException.class, () -> banque.connecter("gina", "faux"));
            assertEquals("Identifiant ou mot de passe incorrect.", e.getMessage());
        }
        BourseException e = assertThrows(BourseException.class, () -> banque.connecter("gina", "secret"));
        assertTrue(e.getMessage().startsWith("Trop de tentatives"), e.getMessage());
    }

    @Test
    @DisplayName("Un identifiant inconnu donne exactement la même réponse qu'un mauvais mot de passe")
    void identifiantInconnu() {
        BourseException e = assertThrows(BourseException.class, () -> banque.connecter("personne", "x"));
        assertEquals("Identifiant ou mot de passe incorrect.", e.getMessage());
    }

    @Test
    @DisplayName("Limiteur : blocage de 30 s, doublé à chaque récidive, remis à zéro par une réussite")
    void limiteur() throws Exception {
        AtomicLong t = new AtomicLong(0);
        Limiteur l = new Limiteur(5, Duration.ofMinutes(15), Duration.ofSeconds(30), Duration.ofMinutes(15), t::get);
        for (int i = 0; i < 5; i++) {
            l.verifier("k");
            l.echec("k");
        }
        assertThrows(BourseException.class, () -> l.verifier("k"));
        t.addAndGet(30_001);
        l.verifier("k");
        for (int i = 0; i < 5; i++) {
            l.echec("k");
        }
        t.addAndGet(30_001);
        assertThrows(BourseException.class, () -> l.verifier("k"), "deuxième blocage : 60 s");
        t.addAndGet(30_000);
        l.verifier("k");
        l.succes("k");
        l.echec("k");
        l.verifier("k");
        l.verifier("autre");
    }

    // ------------------------------------------------------------------ gros porteurs

    @Test
    @DisplayName("Gros porteur : mot de passe obligatoire, vérifié à chaque connexion, capital plafonné")
    void grosPorteurProtege() throws Exception {
        assertThrows(BourseException.class, () -> marche.connecterGrosPorteur("Fonds", "court", 1_000_000));
        assertThrows(BourseException.class, () -> marche.connecterGrosPorteur("Fonds", "fonds-secret", 1e12),
                "capital illimité refusé");
        assertThrows(BourseException.class, () -> marche.connecterGrosPorteur("Fonds", "fonds-secret", Double.NaN));
        String j = marche.connecterGrosPorteur("Fonds", "fonds-secret", 1_000_000);
        assertNotNull(j);
        BourseException e = assertThrows(BourseException.class,
                () -> marche.connecterGrosPorteur("Fonds", "pas-le-bon", 1_000_000));
        assertEquals("Nom ou mot de passe incorrect.", e.getMessage());
        // Rouvrir le compte ne recrédite pas de capital.
        String j2 = marche.connecterGrosPorteur("Fonds", "fonds-secret", 100_000_000);
        assertEquals(1_000_000, marche.compteGrosPorteur(j2).liquidites(), 1e-9);
    }

    @Test
    @DisplayName("Un gros porteur d'une ancienne version (sans mot de passe) est protégé à sa première connexion")
    void grosPorteurAncien() throws Exception {
        Compte ancien = new Compte("Fonds Historique");
        synchronized (ancien) {
            ancien.crediter(500_000_00L, "Apport initial");
        }
        marche.ajouterGrosPorteurRestaure(ancien);
        assertNotNull(marche.connecterGrosPorteur("Fonds Historique", "nouveau-mdp", 0));
        assertThrows(BourseException.class, () -> marche.connecterGrosPorteur("Fonds Historique", "autre-mdp", 0));
    }

    @Test
    @DisplayName("Session de gros porteur : un jeton inventé est refusé")
    void sessionGrosPorteur() {
        assertThrows(SessionExpiree.class, () -> marche.compteGrosPorteur("inventé"));
    }
}
