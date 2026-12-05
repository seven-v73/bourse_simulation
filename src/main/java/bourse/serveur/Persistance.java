package bourse.serveur;

import bourse.commun.ExecutionOrdre;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;
import bourse.commun.Sens;
import bourse.commun.TypeOrdre;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Persistance dans une base H2 embarquée : comptes (clients et gros porteurs),
 * portefeuilles, positions, opérations, ordres exécutés, et état des titres avec
 * l'historique de leurs cours.
 *
 * <p>Les écritures passent toutes par un fil unique, dans l'ordre des opérations.
 * L'état d'un compte est copié sous son verrou ({@link Compte#instantane()}), puis
 * écrit dans une transaction. Les opérations sur les comptes (ordres, dépôts...) ne sont
 * confirmées à l'utilisateur qu'une fois écrites ({@link #synchroniser()}), hors de tout
 * verrou ; les cours, eux, sont écrits sans attente. Les montants sont stockés en
 * DECIMAL, exacts au centime. Le rechargement se fait au démarrage, avant l'ouverture
 * du marché.
 */
public final class Persistance implements AutoCloseable {

    static final String CLIENT = "CLIENT";
    static final String GROS_PORTEUR = "GROS_PORTEUR";
    static final String ETABLISSEMENT_MARCHE = "Marché";

    /** Points d'historique conservés par titre (comme le tampon en mémoire). */
    private static final int HISTORIQUE_MAX = 300;

    private static final String[] SCHEMA = {
        """
        CREATE TABLE IF NOT EXISTS compte (
            id            BIGINT AUTO_INCREMENT PRIMARY KEY,
            nature        VARCHAR(16)  NOT NULL,
            etablissement VARCHAR(60)  NOT NULL,
            identifiant   VARCHAR(100) NOT NULL,
            titulaire     VARCHAR(120) NOT NULL,
            sel           VARBINARY(16),
            empreinte     VARBINARY(32),
            iterations    INT,
            liquidites    DECIMAL(19, 2) NOT NULL DEFAULT 0,
            cree_le       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            CONSTRAINT compte_unique UNIQUE (nature, etablissement, identifiant)
        )""",
        """
        CREATE TABLE IF NOT EXISTS portefeuille (
            compte_id BIGINT      NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            nom       VARCHAR(60) NOT NULL,
            rang      INT         NOT NULL,
            PRIMARY KEY (compte_id, nom)
        )""",
        """
        CREATE TABLE IF NOT EXISTS ligne_portefeuille (
            compte_id    BIGINT      NOT NULL,
            portefeuille VARCHAR(60) NOT NULL,
            code         VARCHAR(12) NOT NULL,
            quantite     BIGINT      NOT NULL,
            prix_revient DOUBLE PRECISION NOT NULL,
            PRIMARY KEY (compte_id, portefeuille, code),
            FOREIGN KEY (compte_id, portefeuille) REFERENCES portefeuille (compte_id, nom) ON DELETE CASCADE
        )""",
        """
        CREATE TABLE IF NOT EXISTS operation_compte (
            id             BIGINT AUTO_INCREMENT PRIMARY KEY,
            compte_id      BIGINT       NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            date_operation TIMESTAMP    NOT NULL,
            libelle        VARCHAR(255) NOT NULL,
            montant        DECIMAL(19, 2) NOT NULL
        )""",
        "CREATE INDEX IF NOT EXISTS operation_compte_idx ON operation_compte (compte_id, id)",
        """
        CREATE TABLE IF NOT EXISTS ordre (
            id          BIGINT AUTO_INCREMENT PRIMARY KEY,
            compte_id   BIGINT      NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            date_ordre  TIMESTAMP   NOT NULL,
            code        VARCHAR(12) NOT NULL,
            sens        VARCHAR(6)  NOT NULL,
            quantite    BIGINT      NOT NULL,
            prix        DECIMAL(19, 2) NOT NULL,
            frais       DECIMAL(19, 2) NOT NULL,
            cours_avant DOUBLE PRECISION NOT NULL,
            cours_apres DOUBLE PRECISION NOT NULL
        )""",
        """
        CREATE TABLE IF NOT EXISTS titre (
            code            VARCHAR(12) PRIMARY KEY,
            cours           DOUBLE PRECISION NOT NULL,
            cours_ouverture DOUBLE PRECISION NOT NULL,
            etat_interne    DOUBLE PRECISION NOT NULL,
            mis_a_jour      TIMESTAMP NOT NULL
        )""",
        """
        CREATE TABLE IF NOT EXISTS cours_historique (
            code  VARCHAR(12) NOT NULL,
            pas   BIGINT      NOT NULL,
            cours DOUBLE PRECISION NOT NULL,
            PRIMARY KEY (code, pas)
        )""",
        """
        CREATE TABLE IF NOT EXISTS ordre_attente (
            id           BIGINT PRIMARY KEY,
            compte_id    BIGINT         NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            type_ordre   VARCHAR(8)     NOT NULL,
            sens         VARCHAR(6)     NOT NULL,
            code         VARCHAR(12)    NOT NULL,
            quantite     BIGINT         NOT NULL,
            prix         DECIMAL(19, 2) NOT NULL,
            portefeuille VARCHAR(60)    NOT NULL,
            cree_le      TIMESTAMP      NOT NULL
        )""",
        """
        CREATE TABLE IF NOT EXISTS valeur_historique (
            compte_id BIGINT         NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            instant   TIMESTAMP      NOT NULL,
            valeur    DECIMAL(19, 2) NOT NULL,
            PRIMARY KEY (compte_id, instant)
        )""",
        // Bases créées par les versions précédentes : montants en DECIMAL, nombre d'itérations PBKDF2.
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS iterations INT",
        "ALTER TABLE compte ALTER COLUMN liquidites SET DATA TYPE DECIMAL(19, 2)",
        "ALTER TABLE operation_compte ALTER COLUMN montant SET DATA TYPE DECIMAL(19, 2)",
        "ALTER TABLE ordre ALTER COLUMN prix SET DATA TYPE DECIMAL(19, 2)",
        "ALTER TABLE ordre ALTER COLUMN frais SET DATA TYPE DECIMAL(19, 2)"
    };

    private final Connection cx;
    private final ExecutorService ecriture = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "persistance");
        t.setDaemon(true);
        return t;
    });
    private final String description;

    /** Ouvre (ou crée) la base au chemin JDBC donné. */
    public Persistance(String url, String description) throws SQLException {
        this.description = description;
        cx = DriverManager.getConnection(url, "sa", "");
        try (Statement st = cx.createStatement()) {
            for (String ddl : SCHEMA) {
                st.execute(ddl);
            }
        }
        cx.setAutoCommit(false);
    }

    /**
     * Base stockée dans un fichier ({@code dossier/cotalis.mv.db}). Le mode AUTO_SERVER
     * permet d'ouvrir la même base depuis un autre outil (console H2, DBeaver…)
     * pendant que le serveur tourne.
     */
    public static Persistance fichier(Path dossier) throws SQLException {
        // Le port AUTO_SERVER n'écoute que sur cette machine : la base n'est jamais exposée au réseau.
        if (System.getProperty("h2.bindAddress") == null) {
            System.setProperty("h2.bindAddress", "127.0.0.1");
        }
        Path base = dossier.toAbsolutePath().resolve("cotalis");
        // WRITE_DELAY=0 : chaque transaction validée est écrite aussitôt (rien de perdu si le processus s'arrête net).
        return new Persistance("jdbc:h2:" + base + ";AUTO_SERVER=TRUE;WRITE_DELAY=0", base + ".mv.db");
    }

    public String description() {
        return description;
    }

    // ------------------------------------------------------------------ rechargement

    /** Vrai si aucun compte n'a encore été enregistré (premier démarrage). */
    public boolean estVide() throws SQLException {
        try (Statement st = cx.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM compte")) {
            rs.next();
            return rs.getLong(1) == 0;
        }
    }

    /** Recharge les cours, l'historique et l'horloge du marché. Retourne le nombre de titres restaurés. */
    public int restaurerMarche(Marche marche) throws SQLException {
        int n = 0;
        try (PreparedStatement ps = cx.prepareStatement("SELECT code, cours, cours_ouverture, etat_interne FROM titre");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Titre t = marche.titre(rs.getString(1));
                if (t != null) {
                    t.restaurer(rs.getDouble(2), rs.getDouble(3), rs.getDouble(4), historique(t.getCode()));
                    n++;
                }
            }
        }
        try (Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(pas), 0) FROM cours_historique")) {
            rs.next();
            marche.reprendreAuPas(rs.getLong(1));
        }
        return n;
    }

    private double[] historique(String code) throws SQLException {
        List<Double> points = new ArrayList<>();
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT cours FROM cours_historique WHERE code = ? ORDER BY pas DESC LIMIT " + HISTORIQUE_MAX)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    points.add(rs.getDouble(1));
                }
            }
        }
        Collections.reverse(points);
        return points.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** Recharge les clients d'une banque. Retourne leur nombre. */
    public int restaurerBanque(Banque banque) throws SQLException {
        int n = 0;
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT id, identifiant, titulaire, sel, empreinte, iterations, liquidites FROM compte "
                        + "WHERE nature = ? AND etablissement = ? ORDER BY id")) {
            ps.setString(1, CLIENT);
            ps.setString(2, banque.getNom());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Client c = new Client(rs.getString(2), rs.getString(3), empreinte(rs, 4));
                    remplir(c, rs.getLong(1), Centimes.depuis(rs.getBigDecimal(7)));
                    banque.ajouterClientRestaure(c);
                    n++;
                }
            }
        }
        try (Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM ordre_attente")) {
            rs.next();
            Banque.reprendreNumerotation(rs.getLong(1));
        }
        return n;
    }

    /** Recharge les gros porteurs (leurs positions pèsent sur le marché). Retourne leur nombre. */
    public int restaurerGrosPorteurs(Marche marche) throws SQLException {
        int n = 0;
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT id, identifiant, sel, empreinte, iterations, liquidites FROM compte WHERE nature = ? ORDER BY id")) {
            ps.setString(1, GROS_PORTEUR);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Compte c = new Compte(rs.getString(2));
                    MotDePasse.Empreinte acces = empreinte(rs, 3);
                    if (acces != null) {
                        c.restaurerAcces(acces);
                    }
                    remplir(c, rs.getLong(1), Centimes.depuis(rs.getBigDecimal(6)));
                    marche.ajouterGrosPorteurRestaure(c);
                    n++;
                }
            }
        }
        return n;
    }

    /** Empreinte lue aux colonnes sel, empreinte, iterations (null si le compte n'a pas de mot de passe). */
    private static MotDePasse.Empreinte empreinte(ResultSet rs, int colonneSel) throws SQLException {
        byte[] sel = rs.getBytes(colonneSel);
        byte[] hash = rs.getBytes(colonneSel + 1);
        int iterations = rs.getInt(colonneSel + 2); // NULL (anciennes bases) : 0 = ancien format SHA-256
        return sel == null || hash == null ? null : new MotDePasse.Empreinte(sel, hash, iterations);
    }

    private void remplir(Compte c, long id, long liquidites) throws SQLException {
        List<Operation> operations = new ArrayList<>();
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT date_operation, libelle, montant FROM operation_compte WHERE compte_id = ? ORDER BY id")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    operations.add(new Operation(rs.getTimestamp(1).toLocalDateTime(), rs.getString(2),
                            Centimes.euros(Centimes.depuis(rs.getBigDecimal(3)))));
                }
            }
        }
        synchronized (c) {
            c.restaurer(liquidites, operations);
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT nom FROM portefeuille WHERE compte_id = ? ORDER BY rang")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        c.restaurerPortefeuille(rs.getString(1));
                    }
                }
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT portefeuille, code, quantite, prix_revient FROM ligne_portefeuille WHERE compte_id = ?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        c.restaurerPortefeuille(rs.getString(1)).restaurer(rs.getString(2), rs.getLong(3), rs.getDouble(4));
                    }
                }
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT id, type_ordre, sens, code, quantite, prix, portefeuille, cree_le FROM ordre_attente "
                            + "WHERE compte_id = ? ORDER BY id")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        c.restaurerOrdre(new OrdreEnAttente(rs.getLong(1), TypeOrdre.valueOf(rs.getString(2)),
                                Sens.valueOf(rs.getString(3)), rs.getString(4), rs.getLong(5),
                                rs.getBigDecimal(6).doubleValue(), rs.getString(7), rs.getTimestamp(8).toLocalDateTime()));
                    }
                }
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT instant, valeur FROM (SELECT instant, valeur FROM valeur_historique WHERE compte_id = ? "
                            + "ORDER BY instant DESC LIMIT " + Compte.EVOLUTION_MAX + ") ORDER BY instant")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        c.echantillonner(rs.getTimestamp(1).getTime(), rs.getBigDecimal(2).doubleValue());
                    }
                }
            }
            c.idBase = id;
            c.suiviPar(this, true);
        }
    }

    // ------------------------------------------------------------------ écritures (asynchrones)

    /** Commence à suivre un nouveau compte : crée sa ligne, puis enregistre son état. Appel sous verrou. */
    void inscrire(Compte c, String nature, String etablissement, String identifiant) {
        MotDePasse.Empreinte acces = c.acces();
        String titulaire = c.getTitulaire();
        c.suiviPar(this, false);
        Compte.Instantane etat = c.instantane();
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement(
                    "INSERT INTO compte (nature, etablissement, identifiant, titulaire, sel, empreinte, iterations) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, nature);
                ps.setString(2, etablissement);
                ps.setString(3, identifiant);
                ps.setString(4, titulaire);
                ps.setBytes(5, acces == null ? null : acces.sel());
                ps.setBytes(6, acces == null ? null : acces.hash());
                if (acces == null) {
                    ps.setNull(7, java.sql.Types.INTEGER);
                } else {
                    ps.setInt(7, acces.iterations());
                }
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    c.idBase = rs.getLong(1);
                }
            }
            ecrireCompte(c.idBase, etat);
        });
    }

    /** Nouvelle empreinte de mot de passe (renforcement, mot de passe défini). Appel sous verrou. */
    void accesModifie(Compte c) {
        MotDePasse.Empreinte acces = c.acces();
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement(
                    "UPDATE compte SET sel = ?, empreinte = ?, iterations = ? WHERE id = ?")) {
                ps.setBytes(1, acces.sel());
                ps.setBytes(2, acces.hash());
                ps.setInt(3, acces.iterations());
                ps.setLong(4, c.idBase);
                ps.executeUpdate();
            }
        });
    }

    /** Appel sous le verrou du compte, en fin d'opération. */
    void compteModifie(Compte c) {
        Compte.Instantane etat = c.instantane();
        executer(() -> ecrireCompte(c.idBase, etat));
    }

    void ordreExecute(Compte c, ExecutionOrdre e) {
        LocalDateTime maintenant = LocalDateTime.now();
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement(
                    "INSERT INTO ordre (compte_id, date_ordre, code, sens, quantite, prix, frais, cours_avant, cours_apres) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, c.idBase);
                ps.setTimestamp(2, Timestamp.valueOf(maintenant));
                ps.setString(3, e.code());
                ps.setString(4, e.sens().name());
                ps.setLong(5, e.quantite());
                ps.setBigDecimal(6, Centimes.decimal(Centimes.de(e.prixUnitaire())));
                ps.setBigDecimal(7, Centimes.decimal(Centimes.de(e.frais())));
                ps.setDouble(8, e.coursAvant());
                ps.setDouble(9, e.coursApres());
                ps.executeUpdate();
            }
        });
    }

    /** État des titres après un pas de cotation : {code, cours, ouverture, état interne}. */
    record EtatTitre(String code, double cours, double coursOuverture, double etatInterne) {
    }

    void coursCotes(long pas, List<EtatTitre> titres) {
        LocalDateTime maintenant = LocalDateTime.now();
        executer(() -> {
            try (PreparedStatement maj = cx.prepareStatement(
                    "MERGE INTO titre (code, cours, cours_ouverture, etat_interne, mis_a_jour) KEY (code) VALUES (?, ?, ?, ?, ?)");
                 PreparedStatement point = cx.prepareStatement(
                         "MERGE INTO cours_historique (code, pas, cours) KEY (code, pas) VALUES (?, ?, ?)")) {
                for (EtatTitre t : titres) {
                    maj.setString(1, t.code());
                    maj.setDouble(2, t.cours());
                    maj.setDouble(3, t.coursOuverture());
                    maj.setDouble(4, t.etatInterne());
                    maj.setTimestamp(5, Timestamp.valueOf(maintenant));
                    maj.addBatch();
                    point.setString(1, t.code());
                    point.setLong(2, pas);
                    point.setDouble(3, t.cours());
                    point.addBatch();
                }
                maj.executeBatch();
                point.executeBatch();
            }
            if (pas % 100 == 0) {
                try (PreparedStatement purge = cx.prepareStatement("DELETE FROM cours_historique WHERE pas <= ?")) {
                    purge.setLong(1, pas - HISTORIQUE_MAX);
                    purge.executeUpdate();
                }
            }
        });
    }

    /** Un point de l'évolution de la valeur d'un compte. */
    record PointValeur(Compte compte, long instant, double valeur) {
    }

    private int echantillons;

    void valeursEchantillonnees(List<PointValeur> points) {
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement(
                    "MERGE INTO valeur_historique (compte_id, instant, valeur) KEY (compte_id, instant) VALUES (?, ?, ?)")) {
                for (PointValeur p : points) {
                    if (p.compte().idBase == 0) {
                        continue; // compte pas encore inscrit
                    }
                    ps.setLong(1, p.compte().idBase);
                    ps.setTimestamp(2, new Timestamp(p.instant()));
                    ps.setBigDecimal(3, Centimes.decimal(Centimes.de(p.valeur())));
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            if (++echantillons % 100 == 0) {
                try (PreparedStatement purge = cx.prepareStatement("DELETE FROM valeur_historique WHERE instant < ?")) {
                    purge.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now().minusDays(2)));
                    purge.executeUpdate();
                }
            }
        });
    }

    private void ecrireCompte(long id, Compte.Instantane etat) throws SQLException {
        try (PreparedStatement ps = cx.prepareStatement("UPDATE compte SET liquidites = ? WHERE id = ?")) {
            ps.setBigDecimal(1, Centimes.decimal(etat.liquidites()));
            ps.setLong(2, id);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "MERGE INTO portefeuille (compte_id, nom, rang) KEY (compte_id, nom) VALUES (?, ?, ?)")) {
            int rang = 0;
            for (String nom : etat.portefeuilles()) {
                ps.setLong(1, id);
                ps.setString(2, nom);
                ps.setInt(3, rang++);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = cx.prepareStatement("DELETE FROM ligne_portefeuille WHERE compte_id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO ligne_portefeuille (compte_id, portefeuille, code, quantite, prix_revient) VALUES (?, ?, ?, ?, ?)")) {
            for (Compte.Ligne l : etat.lignes()) {
                ps.setLong(1, id);
                ps.setString(2, l.portefeuille());
                ps.setString(3, l.code());
                ps.setLong(4, l.quantite());
                ps.setDouble(5, l.prixRevient());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO operation_compte (compte_id, date_operation, libelle, montant) VALUES (?, ?, ?, ?)")) {
            for (Operation o : etat.nouvelles()) {
                ps.setLong(1, id);
                ps.setTimestamp(2, Timestamp.valueOf(o.date()));
                ps.setString(3, o.libelle().length() > 255 ? o.libelle().substring(0, 255) : o.libelle());
                ps.setBigDecimal(4, Centimes.decimal(Centimes.de(o.montant())));
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = cx.prepareStatement("DELETE FROM ordre_attente WHERE compte_id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO ordre_attente (id, compte_id, type_ordre, sens, code, quantite, prix, portefeuille, cree_le) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (OrdreEnAttente o : etat.ordres()) {
                ps.setLong(1, o.id());
                ps.setLong(2, id);
                ps.setString(3, o.type().name());
                ps.setString(4, o.sens().name());
                ps.setString(5, o.code());
                ps.setLong(6, o.quantite());
                ps.setBigDecimal(7, Centimes.decimal(Centimes.de(o.prix())));
                ps.setString(8, o.portefeuille());
                ps.setTimestamp(9, Timestamp.valueOf(o.creeLe()));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private interface Ecriture {
        void executer() throws SQLException;
    }

    /** Chaque écriture est une transaction ; une erreur est journalisée sans arrêter le serveur. */
    private void executer(Ecriture e) {
        try {
            ecriture.execute(() -> {
                try {
                    e.executer();
                    cx.commit();
                } catch (SQLException ex) {
                    System.err.println("[Base] Écriture impossible : " + ex.getMessage());
                    try {
                        cx.rollback();
                    } catch (SQLException ignored) {
                        // connexion perdue : rien de plus à faire
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // base fermée (arrêt du serveur) : l'écriture est abandonnée
        }
    }

    /**
     * Attend que toutes les écritures déjà demandées soient validées en base. À appeler
     * hors de tout verrou, avant de confirmer une opération à l'utilisateur.
     */
    void synchroniser() {
        if (Thread.currentThread().getName().equals("persistance")) {
            return; // appel depuis le fil d'écriture lui-même : rien à attendre
        }
        try {
            ecriture.submit(() -> { }).get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // base fermée (arrêt du serveur)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            System.err.println("[Base] Écriture en retard : " + e);
        }
    }

    /** Termine les écritures en attente, puis ferme la base. */
    @Override
    public void close() {
        ecriture.shutdown();
        try {
            if (!ecriture.awaitTermination(10, TimeUnit.SECONDS)) {
                System.err.println("[Base] Des écritures n'ont pas pu être terminées.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            cx.close();
        } catch (SQLException ignored) {
            // déjà fermée
        }
    }
}
