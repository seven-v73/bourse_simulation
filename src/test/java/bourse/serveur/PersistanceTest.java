package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EnregistrementEnAttente;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.PositionInfo;
import bourse.commun.OrdreEnAttente;
import bourse.commun.Sens;
import bourse.commun.TypeOrdre;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.rmi.server.UnicastRemoteObject;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Persistance H2 : tout est retrouvé après un redémarrage")
class PersistanceTest {

    @TempDir
    Path dossier;

    /** Un serveur complet (marché, banque, base), comme au démarrage réel. */
    private final class Serveur implements AutoCloseable {
        final Persistance base;
        final Marche marche;
        final Banque banque;
        final int titres;
        final int clients;
        final int porteurs;

        Serveur() throws Exception {
            base = Persistance.fichier(dossier);
            marche = new Marche(60_000, 60);
            marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.01, 1_000_000));
            marche.ajouterTitre(new Obligation("ET10", "État 10 ans", 1000, 0.04, 10, 0.04, 100_000));
            banque = new Banque("BanqueTest", marche, 0.002, 1.5);
            titres = base.restaurerMarche(marche);
            clients = base.restaurerBanque(banque);
            porteurs = base.restaurerGrosPorteurs(marche);
            marche.utiliser(base);
            banque.utiliser(base);
        }

        @Override
        public void close() throws Exception {
            base.close();
            marche.arreter();
            UnicastRemoteObject.unexportObject(banque, true);
            UnicastRemoteObject.unexportObject(marche, true);
        }
    }

    @Test
    @DisplayName("Gestion différenciée, ordres à terme, messages, comptes clos et règles survivent au redémarrage")
    void gestionConservee() throws Exception {
        long engagement;
        try (Serveur s = new Serveur()) {
            Reglages r = new Reglages();
            s.base.restaurerParametres(r);
            r.modifier(new bourse.commun.ParametresGestion(6, 8, 3_000));
            s.banque.accorderDecouvertMaximum(1_000);
            s.banque.ouvrirCompte("alice", "Alice", "secret", 10_000);
            s.banque.ouvrirCompte("bob", "Bob", "secret", 500);
            s.banque.ouvrirCompte("zoe", "Zoé", "secret", 0);
            String a = s.banque.connecter("alice", "secret");
            String b = s.banque.connecter("bob", "secret");
            s.banque.definirProfil(a, new bourse.commun.ProfilGestion(800, true, 1_000, 4_000, "Principal"));
            engagement = s.banque.ordreATerme(a, null, "NEXA", Sens.ACHAT, 5).id();
            s.banque.virer(a, "BanqueTest", "bob", 120, "Cadeau");
            s.banque.marquerMessagesLus(b);
            s.banque.virer(a, "BanqueTest", "bob", 30, "Reste");
            s.banque.cloturer(s.banque.connecter("zoe", "secret"), "secret");
        }
        try (Serveur s = new Serveur()) {
            Reglages r = new Reglages();
            s.base.restaurerParametres(r);
            assertEquals(6, r.parametres().joursDecouvertMax());
            assertEquals(3_000, r.parametres().seuilInactivite(), 1e-9);

            String a = s.banque.connecter("alice", "secret");
            bourse.commun.ProfilGestion p = s.banque.profil(a);
            assertEquals(800, p.decouvertAutorise(), 1e-9);
            assertTrue(p.virementAutomatique());
            assertEquals(4_000, p.montantCible(), 1e-9);
            EtatCompte e = s.banque.consulterCompte(a);
            assertEquals(1, e.engagements().size());
            assertEquals(engagement, e.engagements().get(0).id());

            String b = s.banque.connecter("bob", "secret");
            List<bourse.commun.MessageClient> m = s.banque.messages(b);
            assertEquals(2, m.size());
            assertEquals(1, m.stream().filter(x -> !x.lu()).count(), "l'état « lu » est conservé");

            assertThrows(BourseException.class, () -> s.banque.connecter("zoe", "secret"));
            assertTrue(s.banque.resumes().stream().anyMatch(c -> c.identifiant().equals("zoe") && c.clos()));
            assertThrows(BourseException.class, () -> s.banque.inscrire("zoe", "Autre", "mot-de-passe-2"));
        }
    }

    @Test
    @DisplayName("Comptes, portefeuilles, positions, historique, cours et gros porteurs survivent au redémarrage")
    void redemarrage() throws Exception {
        EtatCompte avant;
        int operations;
        double coursNexa;
        double[] historique;
        try (Serveur s = new Serveur()) {
            assertTrue(s.base.estVide());
            Client c = s.banque.ouvrirCompte("alice", "Alice", "secret", 10_000);
            synchronized (c) {
                c.creerPortefeuille("PEA");
                c.enregistrer();
            }
            s.banque.ordre(c, null, "NEXA", Sens.ACHAT, 10);
            s.banque.ordre(c, "PEA", "ET10", Sens.ACHAT, 2);
            s.banque.deposer(s.banque.connecter("alice", "secret"), 250);
            String jg = s.marche.connecterGrosPorteur("Fonds", "fonds-secret", 1_000_000);
            s.marche.ordreGrosPorteur(jg, "NEXA", Sens.ACHAT, 5_000);
            s.marche.pasDeCotation();
            s.marche.pasDeCotation();

            synchronized (c) {
                avant = c.etat(s.marche, "BanqueTest");
                operations = c.historique().size();
            }
            coursNexa = s.marche.titre("NEXA").getCours();
            historique = s.marche.titre("NEXA").historique();
        }

        try (Serveur s = new Serveur()) {
            assertFalse(s.base.estVide());
            assertEquals(2, s.titres);
            assertEquals(1, s.clients);
            assertEquals(1, s.porteurs);
            assertEquals(coursNexa, s.marche.titre("NEXA").getCours(), 1e-9);
            // Seuls les pas de cotation sont historisés (pas les cours intermédiaires des ordres).
            double[] relu = s.marche.titre("NEXA").historique();
            assertEquals(2, relu.length);
            assertEquals(historique[historique.length - 1], relu[1], 1e-9);

            String jeton = s.banque.connecter("alice", "secret");
            EtatCompte apres = s.banque.consulterCompte(jeton);
            assertEquals(avant.liquidites(), apres.liquidites(), 1e-6);
            assertEquals(List.of("Principal", "PEA"), apres.portefeuilles().stream().map(EtatPortefeuille::nom).toList());
            for (int i = 0; i < 2; i++) {
                List<PositionInfo> a = avant.portefeuilles().get(i).positions();
                List<PositionInfo> b = apres.portefeuilles().get(i).positions();
                assertEquals(a.size(), b.size());
                for (int j = 0; j < a.size(); j++) {
                    assertEquals(a.get(j).code(), b.get(j).code());
                    assertEquals(a.get(j).quantite(), b.get(j).quantite());
                    assertEquals(a.get(j).prixRevient(), b.get(j).prixRevient(), 1e-9);
                }
            }
            assertEquals(operations, s.banque.historique(jeton).size());
            assertThrows(BourseException.class, () -> s.banque.connecter("alice", "mauvais"));

            // Le gros porteur retrouve son compte (le capital indiqué est ignoré).
            String jg = s.marche.connecterGrosPorteur("Fonds", "fonds-secret", 0);
            long nexa = s.marche.compteGrosPorteur(jg).portefeuilles().get(0).positions().stream()
                    .filter(p -> p.code().equals("NEXA")).mapToLong(PositionInfo::quantite).sum();
            assertEquals(5_000, nexa);
        }
    }

    @Test
    @DisplayName("Un compte ouvert en ligne est enregistré, et l'identifiant ne peut pas être repris")
    void inscription() throws Exception {
        try (Serveur s = new Serveur()) {
            String jeton = s.banque.inscrire("Dave", "Dave Test", "motdepasse");
            assertEquals(Banque.DEPOT_BIENVENUE, s.banque.consulterCompte(jeton).liquidites(), 1e-9);
            assertThrows(BourseException.class, () -> s.banque.inscrire("dave", "Autre", "abcd"));
            assertThrows(BourseException.class, () -> s.banque.inscrire("x", "Trop court", "abcd"));
        }
        try (Serveur s = new Serveur()) {
            assertEquals(1, s.clients);
            assertEquals(Banque.DEPOT_BIENVENUE, s.banque.consulterCompte(s.banque.connecter("dave", "motdepasse")).liquidites(), 1e-9);
        }
    }

    @Test
    @DisplayName("Chaque ordre exécuté est journalisé dans la table ordre")
    void journalDesOrdres() throws Exception {
        try (Serveur s = new Serveur()) {
            Client c = s.banque.ouvrirCompte("bob", "Bob", "secret", 100_000);
            s.banque.ordre(c, null, "NEXA", Sens.ACHAT, 30);
            s.banque.ordre(c, null, "NEXA", Sens.VENTE, 10);
            assertThrows(BourseException.class, () -> s.banque.ordre(c, null, "NEXA", Sens.VENTE, 1_000));
        }
        try (Connection cx = DriverManager.getConnection("jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis"), "sa", "");
             Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT sens, quantite FROM ordre ORDER BY id")) {
            assertTrue(rs.next());
            assertArrayEquals(new Object[]{"ACHAT", 30L}, new Object[]{rs.getString(1), rs.getLong(2)});
            assertTrue(rs.next());
            assertArrayEquals(new Object[]{"VENTE", 10L}, new Object[]{rs.getString(1), rs.getLong(2)});
            assertFalse(rs.next(), "un ordre refusé ne doit pas être journalisé");
        }
    }

    @Test
    @DisplayName("Ordres en attente, évolution de la valeur et empreintes PBKDF2 survivent au redémarrage")
    void ordresEtEvolution() throws Exception {
        long id;
        try (Serveur s = new Serveur()) {
            s.banque.ouvrirCompte("ines", "Inès", "secret-ines", 50_000);
            String j = s.banque.connecter("ines", "secret-ines");
            id = s.banque.placerOrdre(j, null, "NEXA", Sens.ACHAT, 10, TypeOrdre.LIMITE, 80).id();
            s.banque.echantillonner(1_000);
            s.banque.echantillonner(2_000);
        }
        try (Serveur s = new Serveur()) {
            String j = s.banque.connecter("ines", "secret-ines");
            EtatCompte e = s.banque.consulterCompte(j);
            assertEquals(1, e.ordres().size());
            OrdreEnAttente o = e.ordres().get(0);
            assertEquals(id, o.id());
            assertEquals(80, o.prix(), 0);
            assertEquals(TypeOrdre.LIMITE, o.type());
            assertTrue(s.banque.evolution(j).taille() >= 2, "points d'évolution relus");
            long suivant = s.banque.placerOrdre(j, null, "NEXA", Sens.ACHAT, 1, TypeOrdre.LIMITE, 70).id();
            assertTrue(suivant > id, "la numérotation reprend après le plus grand numéro");
        }
        try (Connection cx = DriverManager.getConnection("jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis"), "sa", "");
             Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT iterations, empreinte FROM compte WHERE identifiant = 'ines'")) {
            assertTrue(rs.next());
            assertEquals(MotDePasse.ITERATIONS, rs.getInt(1));
            assertEquals(32, rs.getBytes(2).length);
        }
    }

    @Test
    @DisplayName("Une opération confirmée est déjà écrite en base (lisible par une autre connexion)")
    void ecritureConfirmee() throws Exception {
        try (Serveur s = new Serveur()) {
            s.banque.ouvrirCompte("jules", "Jules", "secret", 1_000);
            String j = s.banque.connecter("jules", "secret");
            s.banque.deposer(j, 234.56);
            try (Connection cx = DriverManager.getConnection(
                    "jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis") + ";AUTO_SERVER=TRUE", "sa", "");
                 Statement st = cx.createStatement();
                 ResultSet rs = st.executeQuery("SELECT liquidites FROM compte WHERE identifiant = 'jules'")) {
                assertTrue(rs.next());
                assertEquals(new java.math.BigDecimal("1234.56"), rs.getBigDecimal(1));
            }
        }
    }

    @Test
    @DisplayName("Une écriture refusée par la base n'est pas confirmée, puis est rattrapée sans perte ni doublon")
    void ecritureRefusee() throws Exception {
        String url = "jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis") + ";AUTO_SERVER=TRUE";
        EtatCompte avant;
        int operations;
        try (Serveur s = new Serveur();
             Connection autre = DriverManager.getConnection(url, "sa", "");
             Statement st = autre.createStatement()) {
            Client c = s.banque.ouvrirCompte("kim", "Kim", "secret", 10_000);
            String j = s.banque.connecter("kim", "secret");

            // Panne : la table de l'historique disparaît, toute écriture du compte échoue.
            st.execute("ALTER TABLE operation_compte RENAME TO operation_compte_cachee");
            assertThrows(EnregistrementEnAttente.class, () -> s.banque.acheter(j, null, "NEXA", 5));
            assertThrows(EnregistrementEnAttente.class, () -> s.banque.deposer(j, 100));
            assertEquals(new java.math.BigDecimal("10000.00"), liquiditesEnBase(st, "kim"),
                    "rien n'est validé tant que la base refuse l'écriture");
            assertEquals(0, compter(st, "SELECT COUNT(*) FROM ordre"));

            // La base revient : le pas de cotation suivant réécrit le compte.
            st.execute("ALTER TABLE operation_compte_cachee RENAME TO operation_compte");
            s.marche.pasDeCotation();
            c.attendreEnregistrement();

            synchronized (c) {
                avant = c.etat(s.marche, "BanqueTest");
                operations = c.historique().size();
            }
            assertEquals(3, operations, "dépôt initial, achat, dépôt");
            assertEquals(Centimes.decimal(Centimes.de(avant.liquidites())), liquiditesEnBase(st, "kim"));
            assertEquals(3, compter(st, "SELECT COUNT(*) FROM operation_compte"), "aucune opération perdue ni doublée");
            assertEquals(1, compter(st, "SELECT COUNT(*) FROM ordre"), "l'ordre exécuté est journalisé une fois");

            // Une opération normale ensuite n'écrit que la nouveauté.
            s.banque.retirer(j, 50);
            assertEquals(4, compter(st, "SELECT COUNT(*) FROM operation_compte"));
            synchronized (c) {
                avant = c.etat(s.marche, "BanqueTest");
                operations = c.historique().size();
            }
        }
        try (Serveur s = new Serveur()) {
            String j = s.banque.connecter("kim", "secret");
            EtatCompte apres = s.banque.consulterCompte(j);
            assertEquals(avant.liquidites(), apres.liquidites(), 1e-9);
            assertEquals(5, apres.portefeuilles().get(0).positions().get(0).quantite());
            assertEquals(operations, s.banque.historique(j).size());
        }
    }

    @Test
    @DisplayName("Un compte dont la création en base a échoué est créé à l'écriture suivante")
    void inscriptionRattrapee() throws Exception {
        String url = "jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis") + ";AUTO_SERVER=TRUE";
        try (Serveur s = new Serveur();
             Connection autre = DriverManager.getConnection(url, "sa", "");
             Statement st = autre.createStatement()) {
            st.execute("ALTER TABLE compte RENAME TO compte_cache");
            assertThrows(EnregistrementEnAttente.class, () -> s.banque.inscrire("lea", "Léa", "secret-lea"));
            st.execute("ALTER TABLE compte_cache RENAME TO compte");
            s.marche.pasDeCotation();
            String j = s.banque.connecter("lea", "secret-lea"); // le compte existe en mémoire
            s.banque.deposer(j, 1); // attend aussi la réécriture lancée par le pas de cotation
        }
        try (Serveur s = new Serveur()) {
            assertEquals(1, s.clients);
            String j = s.banque.connecter("lea", "secret-lea");
            assertEquals(Banque.DEPOT_BIENVENUE + 1, s.banque.consulterCompte(j).liquidites(), 1e-9);
            assertEquals(2, s.banque.historique(j).size());
        }
    }

    private static java.math.BigDecimal liquiditesEnBase(Statement st, String identifiant) throws Exception {
        try (ResultSet rs = st.executeQuery("SELECT liquidites FROM compte WHERE identifiant = '" + identifiant + "'")) {
            assertTrue(rs.next());
            return rs.getBigDecimal(1);
        }
    }

    private static long compter(Statement st, String requete) throws Exception {
        try (ResultSet rs = st.executeQuery(requete)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    @DisplayName("Une base de l'ancienne version (montants DOUBLE, empreintes SHA-256) est migrée sans perte")
    void migrationAncienneBase() throws Exception {
        byte[] sel = new byte[16];
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        md.update(sel);
        byte[] hash = md.digest("ancien".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try (Connection cx = DriverManager.getConnection("jdbc:h2:" + dossier.toAbsolutePath().resolve("cotalis"), "sa", "");
             Statement st = cx.createStatement()) {
            st.execute("""
                    CREATE TABLE compte (id BIGINT AUTO_INCREMENT PRIMARY KEY, nature VARCHAR(16) NOT NULL,
                        etablissement VARCHAR(60) NOT NULL, identifiant VARCHAR(100) NOT NULL, titulaire VARCHAR(120) NOT NULL,
                        sel VARBINARY(16), empreinte VARBINARY(32), liquidites DOUBLE PRECISION NOT NULL DEFAULT 0,
                        cree_le TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT compte_unique UNIQUE (nature, etablissement, identifiant))""");
            st.execute("""
                    CREATE TABLE operation_compte (id BIGINT AUTO_INCREMENT PRIMARY KEY, compte_id BIGINT NOT NULL
                        REFERENCES compte (id) ON DELETE CASCADE, date_operation TIMESTAMP NOT NULL,
                        libelle VARCHAR(255) NOT NULL, montant DOUBLE PRECISION NOT NULL)""");
            try (var ps = cx.prepareStatement("INSERT INTO compte (nature, etablissement, identifiant, titulaire, sel, empreinte, liquidites) "
                    + "VALUES ('CLIENT', 'BanqueTest', 'vieux', 'Vieux Client', ?, ?, 1234.5678)")) {
                ps.setBytes(1, sel);
                ps.setBytes(2, hash);
                ps.executeUpdate();
            }
            st.execute("INSERT INTO operation_compte (compte_id, date_operation, libelle, montant) "
                    + "VALUES (1, CURRENT_TIMESTAMP, 'Dépôt initial', 1234.5678)");
        }
        try (Serveur s = new Serveur()) {
            assertEquals(1, s.clients);
            String j = s.banque.connecter("vieux", "ancien");
            assertEquals(1234.57, s.banque.consulterCompte(j).liquidites(), 0, "arrondi au centime");
            assertEquals(1234.57, s.banque.historique(j).get(0).montant(), 0);
        }
        try (Serveur s = new Serveur()) {
            assertNotNull(s.banque.connecter("vieux", "ancien"), "empreinte renforcée et enregistrée");
        }
    }
}
