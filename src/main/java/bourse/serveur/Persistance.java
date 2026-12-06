package bourse.serveur;

import bourse.commun.EngagementTerme;
import bourse.commun.EnregistrementEnAttente;
import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Persistance dans une base H2 embarquée : comptes (clients et gros porteurs),
 * portefeuilles, positions, opérations, ordres exécutés, et état des titres avec
 * l'historique de leurs cours.
 *
 * <p>Les écritures passent toutes par un fil unique, dans l'ordre des opérations.
 * L'état d'un compte est copié sous son verrou ({@link Compte#instantane()}), puis
 * écrit dans une transaction. Les opérations sur les comptes (ordres, dépôts...) ne sont
 * confirmées à l'utilisateur qu'une fois validées ({@link #attendre(Future)}), hors de tout
 * verrou : si la base refuse l'écriture, l'utilisateur en est averti et le compte est
 * réécrit en entier au pas de cotation suivant ({@link #reessayer()}). Les cours, eux,
 * sont écrits sans attente. Les montants sont stockés en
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
        "ALTER TABLE ordre ALTER COLUMN frais SET DATA TYPE DECIMAL(19, 2)",
        // Gestion différenciée, suivi des comptes et clôture.
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS decouvert DECIMAL(19, 2) DEFAULT 0 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS virement_auto BOOLEAN DEFAULT FALSE NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS seuil_bas DECIMAL(19, 2) DEFAULT 1000 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS cible DECIMAL(19, 2) DEFAULT 5000 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS portefeuille_source VARCHAR(60)",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS negatif_depuis BIGINT DEFAULT -1 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS pas_derniere_operation BIGINT DEFAULT -1 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS alerte_decouvert BOOLEAN DEFAULT FALSE NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS alerte_inactivite BOOLEAN DEFAULT FALSE NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS messages_lus BIGINT DEFAULT 0 NOT NULL",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS cloture_le TIMESTAMP",
        "ALTER TABLE compte ADD COLUMN IF NOT EXISTS motif_cloture VARCHAR(255)",
        """
        CREATE TABLE IF NOT EXISTS engagement_terme (
            id               BIGINT PRIMARY KEY,
            compte_id        BIGINT         NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            sens             VARCHAR(6)     NOT NULL,
            code             VARCHAR(12)    NOT NULL,
            quantite         BIGINT         NOT NULL,
            prix             DECIMAL(19, 2) NOT NULL,
            frais            DECIMAL(19, 2) NOT NULL,
            montant          DECIMAL(19, 2) NOT NULL,
            portefeuille     VARCHAR(60)    NOT NULL,
            cree_le          TIMESTAMP      NOT NULL,
            date_simulee     VARCHAR(40)    NOT NULL,
            echeance         VARCHAR(7)     NOT NULL,
            echeance_libelle VARCHAR(40)    NOT NULL
        )""",
        """
        CREATE TABLE IF NOT EXISTS message_client (
            compte_id    BIGINT        NOT NULL REFERENCES compte (id) ON DELETE CASCADE,
            id           BIGINT        NOT NULL,
            date_message TIMESTAMP     NOT NULL,
            date_simulee VARCHAR(40)   NOT NULL,
            nature       VARCHAR(30)   NOT NULL,
            titre        VARCHAR(200)  NOT NULL,
            texte        VARCHAR(1000) NOT NULL,
            PRIMARY KEY (compte_id, id)
        )""",
        """
        CREATE TABLE IF NOT EXISTS influence (
            id           BIGINT AUTO_INCREMENT PRIMARY KEY,
            pas          BIGINT           NOT NULL,
            date_simulee VARCHAR(40)      NOT NULL,
            porteur      VARCHAR(100)     NOT NULL,
            code         VARCHAR(12)      NOT NULL,
            sens         VARCHAR(6)       NOT NULL,
            quantite     BIGINT           NOT NULL,
            cours_avant  DOUBLE PRECISION NOT NULL,
            cours_apres  DOUBLE PRECISION NOT NULL
        )""",
        """
        CREATE TABLE IF NOT EXISTS parametre (
            cle    VARCHAR(40)  PRIMARY KEY,
            valeur VARCHAR(100) NOT NULL
        )"""
    };

    private final Connection cx;
    private final ExecutorService ecriture = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "persistance");
        t.setDaemon(true);
        return t;
    });
    private final String description;
    /** Comptes dont une écriture a échoué, à réécrire. */
    private final java.util.Set<Compte> aReecrire = java.util.concurrent.ConcurrentHashMap.newKeySet();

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
                "SELECT id, identifiant, titulaire, sel, empreinte, iterations, liquidites, cloture_le, motif_cloture "
                        + "FROM compte WHERE nature = ? AND etablissement = ? ORDER BY id")) {
            ps.setString(1, CLIENT);
            ps.setString(2, banque.getNom());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (rs.getTimestamp(8) != null) { // compte clôturé : gardé pour la liste de l'administration
                        double solde = rs.getBigDecimal(7).doubleValue();
                        banque.ajouterCompteClos(new bourse.commun.ResumeCompte(banque.getNom(), rs.getString(2),
                                rs.getString(3), solde, solde, 0, 0, 0, -1, 0, false, true,
                                rs.getTimestamp(8).toLocalDateTime().toLocalDate() + " — " + rs.getString(9)));
                        continue;
                    }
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
        try (Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM engagement_terme")) {
            rs.next();
            Marche.reprendreNumerotationTerme(rs.getLong(1));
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
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT id, sens, code, quantite, prix, frais, montant, portefeuille, cree_le, date_simulee, echeance, "
                            + "echeance_libelle FROM engagement_terme WHERE compte_id = ? ORDER BY id")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        c.restaurerEngagement(new EngagementTerme(rs.getLong(1), Sens.valueOf(rs.getString(2)),
                                rs.getString(3), rs.getLong(4), rs.getBigDecimal(5).doubleValue(),
                                rs.getBigDecimal(6).doubleValue(), rs.getBigDecimal(7).doubleValue(), rs.getString(8),
                                rs.getTimestamp(9).toLocalDateTime(), rs.getString(10), rs.getString(11), rs.getString(12)));
                    }
                }
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT id, date_message, date_simulee, nature, titre, texte FROM (SELECT * FROM message_client "
                            + "WHERE compte_id = ? ORDER BY id DESC LIMIT " + Compte.MESSAGES_MAX + ") ORDER BY id")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        NatureMessage nature;
                        try {
                            nature = NatureMessage.valueOf(rs.getString(4));
                        } catch (IllegalArgumentException e) {
                            nature = NatureMessage.INFORMATION;
                        }
                        c.restaurerMessage(new MessageClient(rs.getLong(1), rs.getTimestamp(2).toLocalDateTime(),
                                rs.getString(3), nature, rs.getString(5), rs.getString(6), false));
                    }
                }
            }
            try (PreparedStatement ps = cx.prepareStatement(
                    "SELECT decouvert, virement_auto, seuil_bas, cible, portefeuille_source, negatif_depuis, "
                            + "pas_derniere_operation, alerte_decouvert, alerte_inactivite, messages_lus, cloture_le, "
                            + "motif_cloture FROM compte WHERE id = ?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Timestamp clos = rs.getTimestamp(11);
                        c.restaurerGestion(new Compte.Gestion(Centimes.depuis(rs.getBigDecimal(1)), rs.getBoolean(2),
                                Centimes.depuis(rs.getBigDecimal(3)), Centimes.depuis(rs.getBigDecimal(4)),
                                rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getBoolean(8), rs.getBoolean(9),
                                rs.getLong(10), clos == null ? null : clos.toLocalDateTime(), rs.getString(12)));
                    }
                }
            }
            c.idBase = id;
            c.suiviPar(this, null);
        }
    }

    // ------------------------------------------------------------------ écritures (asynchrones)

    /**
     * Commence à suivre un nouveau compte : sa ligne est créée en base à sa première
     * écriture, avec son état. Appel sous verrou.
     */
    void inscrire(Compte c, String nature, String etablissement, String identifiant) {
        c.suiviPar(this, new Compte.Inscription(nature, etablissement, identifiant));
        c.enregistrer();
    }

    /**
     * Appel sous le verrou du compte, en fin d'opération : écrit tout ce qui n'est pas encore
     * validé en base (état, nouvelles opérations, ordres exécutés) dans une seule transaction.
     *
     * @return l'écriture, à attendre avec {@link #attendre(Future)} (null si la base est fermée)
     */
    Future<?> compteModifie(Compte c) {
        Compte.Instantane etat = c.instantane();
        return executer(() -> {
            long id = ecrireCompte(c, etat);
            return () -> {
                // Validé : les prochaines écritures ne renverront pas ces opérations.
                c.idBase = id;
                c.operationsEnregistrees = Math.max(c.operationsEnregistrees,
                        etat.debutOperations() + etat.nouvelles().size());
                if (!etat.executions().isEmpty()) {
                    c.executionsJournalisees = Math.max(c.executionsJournalisees,
                            etat.executions().get(etat.executions().size() - 1).numero());
                }
                if (!etat.nouveauxMessages().isEmpty()) {
                    c.messagesEnregistres = Math.max(c.messagesEnregistres,
                            etat.nouveauxMessages().get(etat.nouveauxMessages().size() - 1).id());
                }
            };
        }, c);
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
            return null;
        }, null);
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
            return null;
        }, null);
    }

    /**
     * Écrit l'état d'un compte (dans la transaction en cours) et retourne l'identifiant de sa
     * ligne, créée ici si elle n'existe pas encore. Seul ce qui n'est pas déjà validé est ajouté.
     */
    private long ecrireCompte(Compte c, Compte.Instantane etat) throws SQLException {
        long id = c.idBase;
        MotDePasse.Empreinte acces = etat.acces();
        if (id == 0) {
            id = creerLigne(etat);
        }
        Compte.Gestion g = etat.gestion();
        try (PreparedStatement ps = cx.prepareStatement(
                "UPDATE compte SET liquidites = ?, sel = ?, empreinte = ?, iterations = ?, decouvert = ?, virement_auto = ?, "
                        + "seuil_bas = ?, cible = ?, portefeuille_source = ?, negatif_depuis = ?, pas_derniere_operation = ?, "
                        + "alerte_decouvert = ?, alerte_inactivite = ?, messages_lus = ?, cloture_le = ?, motif_cloture = ? "
                        + "WHERE id = ?")) {
            ps.setBigDecimal(1, Centimes.decimal(etat.liquidites()));
            ps.setBytes(2, acces == null ? null : acces.sel());
            ps.setBytes(3, acces == null ? null : acces.hash());
            if (acces == null) {
                ps.setNull(4, java.sql.Types.INTEGER);
            } else {
                ps.setInt(4, acces.iterations());
            }
            ps.setBigDecimal(5, Centimes.decimal(g.decouvert()));
            ps.setBoolean(6, g.virementAuto());
            ps.setBigDecimal(7, Centimes.decimal(g.seuilBas()));
            ps.setBigDecimal(8, Centimes.decimal(g.cible()));
            ps.setString(9, g.portefeuilleSource());
            ps.setLong(10, g.negatifDepuis());
            ps.setLong(11, g.pasDerniereOperation());
            ps.setBoolean(12, g.alerteDecouvert());
            ps.setBoolean(13, g.alerteInactivite());
            ps.setLong(14, g.messagesLus());
            ps.setTimestamp(15, g.clotureLe() == null ? null : Timestamp.valueOf(g.clotureLe()));
            ps.setString(16, g.motifCloture() == null ? null
                    : g.motifCloture().length() > 255 ? g.motifCloture().substring(0, 255) : g.motifCloture());
            ps.setLong(17, id);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("compte n° " + id + " introuvable en base");
            }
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
        // Opérations : celles qu'une écriture précédente a déjà validées sont sautées.
        List<Operation> nouvelles = etat.nouvelles();
        int dejaValidees = Math.max(0, c.operationsEnregistrees - etat.debutOperations());
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO operation_compte (compte_id, date_operation, libelle, montant) VALUES (?, ?, ?, ?)")) {
            for (Operation o : nouvelles.subList(Math.min(dejaValidees, nouvelles.size()), nouvelles.size())) {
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
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO ordre (compte_id, date_ordre, code, sens, quantite, prix, frais, cours_avant, cours_apres) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            long journalisees = c.executionsJournalisees;
            for (Compte.ExecutionAJournaliser x : etat.executions()) {
                if (x.numero() <= journalisees) {
                    continue;
                }
                ExecutionOrdre e = x.execution();
                ps.setLong(1, id);
                ps.setTimestamp(2, Timestamp.valueOf(x.date()));
                ps.setString(3, e.code());
                ps.setString(4, e.sens().name());
                ps.setLong(5, e.quantite());
                ps.setBigDecimal(6, Centimes.decimal(Centimes.de(e.prixUnitaire())));
                ps.setBigDecimal(7, Centimes.decimal(Centimes.de(e.frais())));
                ps.setDouble(8, e.coursAvant());
                ps.setDouble(9, e.coursApres());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = cx.prepareStatement("DELETE FROM engagement_terme WHERE compte_id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO engagement_terme (id, compte_id, sens, code, quantite, prix, frais, montant, portefeuille, "
                        + "cree_le, date_simulee, echeance, echeance_libelle) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (EngagementTerme e : etat.engagements()) {
                ps.setLong(1, e.id());
                ps.setLong(2, id);
                ps.setString(3, e.sens().name());
                ps.setString(4, e.code());
                ps.setLong(5, e.quantite());
                ps.setBigDecimal(6, Centimes.decimal(Centimes.de(e.prix())));
                ps.setBigDecimal(7, Centimes.decimal(Centimes.de(e.frais())));
                ps.setBigDecimal(8, Centimes.decimal(Centimes.de(e.montant())));
                ps.setString(9, e.portefeuille());
                ps.setTimestamp(10, Timestamp.valueOf(e.creeLe()));
                ps.setString(11, e.dateSimulee());
                ps.setString(12, e.echeance());
                ps.setString(13, e.echeanceLibelle());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        long messagesValides = c.messagesEnregistres;
        try (PreparedStatement ps = cx.prepareStatement(
                "MERGE INTO message_client (compte_id, id, date_message, date_simulee, nature, titre, texte) "
                        + "KEY (compte_id, id) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (MessageClient m : etat.nouveauxMessages()) {
                if (m.id() <= messagesValides) {
                    continue;
                }
                ps.setLong(1, id);
                ps.setLong(2, m.id());
                ps.setTimestamp(3, Timestamp.valueOf(m.date()));
                ps.setString(4, m.dateSimulee());
                ps.setString(5, m.nature().name());
                ps.setString(6, tronquer(m.titre(), 200));
                ps.setString(7, tronquer(m.texte(), 1000));
                ps.addBatch();
            }
            ps.executeBatch();
        }
        return id;
    }

    private static String tronquer(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }

    /** Intervention d'un gros porteur, gardée pour les graphiques des composantes. */
    void influenceEnregistree(bourse.commun.InfluenceInfo i) {
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement(
                    "INSERT INTO influence (pas, date_simulee, porteur, code, sens, quantite, cours_avant, cours_apres) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, i.pas());
                ps.setString(2, i.date());
                ps.setString(3, tronquer(i.porteur(), 100));
                ps.setString(4, i.code());
                ps.setString(5, i.sens().name());
                ps.setLong(6, i.quantite());
                ps.setDouble(7, i.coursAvant());
                ps.setDouble(8, i.coursApres());
                ps.executeUpdate();
            }
            if (i.pas() % 50 == 0) {
                try (PreparedStatement purge = cx.prepareStatement(
                        "DELETE FROM influence WHERE id < (SELECT COALESCE(MAX(id), 0) - ? FROM influence)")) {
                    purge.setLong(1, Marche.INFLUENCES_MAX);
                    purge.executeUpdate();
                }
            }
            return null;
        }, null);
    }

    /** Recharge les dernières interventions des gros porteurs. */
    public int restaurerInfluences(Marche marche) throws SQLException {
        int n = 0;
        try (PreparedStatement ps = cx.prepareStatement(
                "SELECT pas, date_simulee, porteur, code, sens, quantite, cours_avant, cours_apres FROM "
                        + "(SELECT * FROM influence ORDER BY id DESC LIMIT " + Marche.INFLUENCES_MAX + ") ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                marche.restaurerInfluence(new bourse.commun.InfluenceInfo(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), Sens.valueOf(rs.getString(5)), rs.getLong(6), rs.getDouble(7), rs.getDouble(8)));
                n++;
            }
        }
        return n;
    }

    /** Règles de gestion (N, M, seuil) relues en base, s'il y en a. */
    public void restaurerParametres(Reglages reglages) throws SQLException {
        java.util.Map<String, String> v = new java.util.HashMap<>();
        try (Statement st = cx.createStatement(); ResultSet rs = st.executeQuery("SELECT cle, valeur FROM parametre")) {
            while (rs.next()) {
                v.put(rs.getString(1), rs.getString(2));
            }
        }
        bourse.commun.ParametresGestion d = bourse.commun.ParametresGestion.parDefaut();
        try {
            reglages.restaurer(new bourse.commun.ParametresGestion(
                    Integer.parseInt(v.getOrDefault("jours_decouvert_max", String.valueOf(d.joursDecouvertMax()))),
                    Integer.parseInt(v.getOrDefault("jours_inactivite", String.valueOf(d.joursInactivite()))),
                    Double.parseDouble(v.getOrDefault("seuil_inactivite", String.valueOf(d.seuilInactivite())))));
        } catch (NumberFormatException e) {
            System.err.println("[Base] Paramètres illisibles, valeurs par défaut : " + e.getMessage());
        }
        reglages.utiliser(this);
    }

    void parametresModifies(bourse.commun.ParametresGestion p) {
        executer(() -> {
            try (PreparedStatement ps = cx.prepareStatement("MERGE INTO parametre (cle, valeur) KEY (cle) VALUES (?, ?)")) {
                for (String[] kv : new String[][]{{"jours_decouvert_max", String.valueOf(p.joursDecouvertMax())},
                        {"jours_inactivite", String.valueOf(p.joursInactivite())},
                        {"seuil_inactivite", String.valueOf(p.seuilInactivite())}}) {
                    ps.setString(1, kv[0]);
                    ps.setString(2, kv[1]);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        }, null);
    }

    private long creerLigne(Compte.Instantane etat) throws SQLException {
        Compte.Inscription ins = etat.inscription();
        if (ins == null) {
            throw new SQLException("compte « " + etat.titulaire() + " » sans ligne en base");
        }
        try (PreparedStatement ps = cx.prepareStatement(
                "INSERT INTO compte (nature, etablissement, identifiant, titulaire) VALUES (?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, ins.nature());
            ps.setString(2, ins.etablissement());
            ps.setString(3, ins.identifiant());
            ps.setString(4, etat.titulaire());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Écriture d'une transaction ; retourne l'action à faire une fois validée (ou null). */
    private interface Ecriture {
        Runnable executer() throws SQLException;
    }

    /**
     * Chaque écriture est une transaction. Une erreur est journalisée sans arrêter le serveur
     * et fait échouer le résultat rendu ; le compte concerné est alors réécrit plus tard
     * ({@link #reessayer()}).
     *
     * @param compte compte dont l'état est écrit (null : cours, évolution...)
     * @return le résultat de l'écriture (null si la base est fermée)
     */
    private Future<?> executer(Ecriture e, Compte compte) {
        try {
            return ecriture.submit(() -> {
                Runnable apres;
                try {
                    apres = e.executer();
                    cx.commit();
                } catch (SQLException ex) {
                    System.err.println("[Base] Écriture impossible : " + ex.getMessage());
                    try {
                        cx.rollback();
                    } catch (SQLException ignored) {
                        // connexion perdue : rien de plus à faire
                    }
                    if (compte != null) {
                        aReecrire.add(compte);
                    }
                    throw ex;
                }
                if (apres != null) {
                    apres.run();
                }
                return null;
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            return null; // base fermée (arrêt du serveur) : l'écriture est abandonnée
        }
    }

    /**
     * Attend qu'une écriture soit validée en base. À appeler hors de tout verrou, avant de
     * confirmer une opération à l'utilisateur.
     *
     * @throws EnregistrementEnAttente si l'écriture a échoué ou tarde : l'opération n'est pas confirmée
     */
    void attendre(Future<?> ecritureDemandee) throws EnregistrementEnAttente {
        if (ecritureDemandee == null || Thread.currentThread().getName().equals("persistance")) {
            return; // base fermée, ou appel depuis le fil d'écriture lui-même
        }
        try {
            ecritureDemandee.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EnregistrementEnAttente("Enregistrement interrompu : l'opération n'est pas confirmée.");
        } catch (ExecutionException e) {
            throw new EnregistrementEnAttente("L'opération est prise en compte mais n'a pas pu être enregistrée "
                    + "(base de données indisponible). Elle sera enregistrée dès que la base répondra.");
        } catch (TimeoutException e) {
            throw new EnregistrementEnAttente("Enregistrement en retard : l'opération est prise en compte "
                    + "mais pas encore confirmée.");
        } catch (java.util.concurrent.CancellationException e) {
            // arrêt du serveur
        }
    }

    /**
     * Réécrit les comptes dont la dernière écriture a échoué (appelé à chaque pas de cotation) :
     * leur état complet, avec les opérations et ordres exécutés manquants, part de nouveau.
     */
    void reessayer() {
        for (Compte c : aReecrire) {
            aReecrire.remove(c);
            synchronized (c) {
                c.enregistrer();
            }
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
