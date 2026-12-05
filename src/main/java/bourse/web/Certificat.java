package bourse.web;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Certificat auto-signé de l'interface web en HTTPS, créé au premier démarrage avec
 * l'outil {@code keytool} du JDK et conservé dans le dossier des données.
 *
 * <p>Il n'est signé par aucune autorité : le navigateur affiche un avertissement à la
 * première visite. L'empreinte SHA-256 affichée au démarrage permet de vérifier, sur le
 * téléphone, que c'est bien celui du serveur. Le chiffrement protège alors les mots de
 * passe et les jetons de session sur le Wi-Fi.
 */
public final class Certificat {

    private static final String ALIAS = "cotalis";
    private static final String FICHIER = "cotalis-web.p12";
    private static final String FICHIER_CLE = "cotalis-web.cle";
    private static final int VALIDITE_JOURS = 825;
    private static final long RENOUVELER_AVANT_MS = TimeUnit.DAYS.toMillis(30);

    private final SSLContext contexte;
    private final String empreinte;
    private final boolean nouveau;

    private Certificat(SSLContext contexte, String empreinte, boolean nouveau) {
        this.contexte = contexte;
        this.empreinte = empreinte;
        this.nouveau = nouveau;
    }

    public SSLContext contexte() {
        return contexte;
    }

    /** Empreinte SHA-256 du certificat, en hexadécimal séparé par des deux-points. */
    public String empreinte() {
        return empreinte;
    }

    /** Vrai si le certificat vient d'être créé (premier démarrage, ou adresse changée). */
    public boolean nouveau() {
        return nouveau;
    }

    /**
     * Charge le certificat du dossier, ou en crée un nouveau s'il manque, s'il ne couvre
     * pas {@code hote} ou s'il expire bientôt.
     */
    public static Certificat preparer(Path dossier, String hote) throws IOException, GeneralSecurityException {
        if (!hote.matches("[A-Za-z0-9.:-]{1,253}")) {
            throw new IOException("Adresse inattendue pour un certificat : " + hote);
        }
        Files.createDirectories(dossier);
        Path magasin = dossier.resolve(FICHIER);
        Path fichierCle = dossier.resolve(FICHIER_CLE);
        boolean cree = false;
        KeyStore ks = null;
        char[] mdp = null;
        if (Files.exists(magasin) && Files.exists(fichierCle)) {
            mdp = Files.readString(fichierCle, StandardCharsets.UTF_8).trim().toCharArray();
            try {
                ks = charger(magasin, mdp);
                if (!convient((X509Certificate) ks.getCertificate(ALIAS), hote)) {
                    ks = null;
                }
            } catch (IOException | GeneralSecurityException e) {
                ks = null; // magasin abîmé ou mot de passe perdu : on le refait
            }
        }
        if (ks == null) {
            mdp = nouveauMotDePasse();
            generer(magasin, fichierCle, mdp, hote);
            ks = charger(magasin, mdp);
            cree = true;
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, mdp);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, new SecureRandom());
        byte[] der = ks.getCertificate(ALIAS).getEncoded();
        String empreinte = HexFormat.ofDelimiter(":").withUpperCase()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(der));
        return new Certificat(ctx, empreinte, cree);
    }

    private static KeyStore charger(Path magasin, char[] mdp) throws IOException, GeneralSecurityException {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(magasin)) {
            ks.load(in, mdp);
        }
        if (!(ks.getCertificate(ALIAS) instanceof X509Certificate)) {
            throw new GeneralSecurityException("Certificat absent du magasin.");
        }
        return ks;
    }

    /** Le certificat couvre-t-il l'adresse, et reste-t-il valable plus de 30 jours ? */
    static boolean convient(X509Certificate c, String hote) throws GeneralSecurityException {
        if (c.getNotAfter().getTime() - System.currentTimeMillis() < RENOUVELER_AVANT_MS) {
            return false;
        }
        Collection<List<?>> noms = c.getSubjectAlternativeNames();
        if (noms == null) {
            return false;
        }
        for (List<?> n : noms) {
            if (n.size() >= 2 && hote.equalsIgnoreCase(String.valueOf(n.get(1)))) {
                return true;
            }
        }
        return false;
    }

    private static char[] nouveauMotDePasse() {
        byte[] octets = new byte[24];
        new SecureRandom().nextBytes(octets);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(octets).toCharArray();
    }

    private static void generer(Path magasin, Path fichierCle, char[] mdp, String hote) throws IOException {
        Path keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().startsWith("win") ? "keytool.exe" : "keytool");
        if (!Files.isExecutable(keytool)) {
            throw new IOException("keytool introuvable dans " + keytool.getParent());
        }
        boolean ip = hote.matches("[0-9.]+") || hote.contains(":");
        String san = (ip ? "ip:" : "dns:") + hote
                + (hote.equals("127.0.0.1") ? "" : ",ip:127.0.0.1")
                + (hote.equalsIgnoreCase("localhost") ? "" : ",dns:localhost");
        Path temporaire = magasin.resolveSibling(FICHIER + ".tmp");
        Files.deleteIfExists(temporaire);
        List<String> commande = new ArrayList<>(List.of(keytool.toString(), "-genkeypair", "-noprompt",
                "-alias", ALIAS, "-keyalg", "EC", "-groupname", "secp256r1", "-sigalg", "SHA256withECDSA",
                "-validity", String.valueOf(VALIDITE_JOURS), "-dname", "CN=Cotalis " + hote + ", O=Cotalis",
                "-ext", "SAN=" + san, "-ext", "EKU=serverAuth",
                "-storetype", "PKCS12", "-keystore", temporaire.toString(),
                "-storepass:env", "COTALIS_MDP", "-keypass:env", "COTALIS_MDP"));
        ProcessBuilder pb = new ProcessBuilder(commande).redirectErrorStream(true);
        pb.environment().put("COTALIS_MDP", new String(mdp)); // jamais sur la ligne de commande
        Process p = pb.start();
        String sortie = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) {
                p.destroyForcibly();
                throw new IOException("keytool a échoué : " + sortie.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Création du certificat interrompue.");
        }
        ecrirePrive(fichierCle, new String(mdp));
        Files.move(temporaire, magasin, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        restreindre(magasin);
    }

    /** Écrit un fichier lisible par le seul propriétaire (quand le système le permet). */
    private static void ecrirePrive(Path f, String contenu) throws IOException {
        Files.deleteIfExists(f);
        try {
            Files.createFile(f, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(f);
        }
        Files.writeString(f, contenu, StandardCharsets.UTF_8);
    }

    private static void restreindre(Path f) {
        try {
            Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // système sans permissions POSIX (Windows) : le dossier de l'utilisateur protège déjà
        }
    }
}
