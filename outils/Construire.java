import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.lang.module.ModuleFinder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Construction de Cotalis, identique sous Windows, Linux et macOS : un seul programme
 * Java, lancé sans compilation préalable ({@code java outils/Construire.java}), qui
 * remplace make, Maven et les scripts propres à chaque système.
 *
 * <pre>
 *   java outils/Construire.java              bibliothèques + bourse.jar (si les sources ont changé)
 *   java outils/Construire.java forcer       recompile tout
 *   java outils/Construire.java paquet       application autonome (Java inclus) dans dist/
 *   java outils/Construire.java reinitialiser  efface la base de données (donnees/)
 * </pre>
 *
 * À lancer depuis le dossier du projet (les scripts lancer.sh et lancer.bat s'en chargent).
 */
public class Construire {

    /** Bibliothèques : fichier dans lib/, chemin sur Maven Central, empreinte SHA-256 attendue. */
    record Bibliotheque(String fichier, String chemin, String sha256) {
    }

    static final List<Bibliotheque> BIBLIOTHEQUES = List.of(
            new Bibliotheque("flatlaf.jar", "com/formdev/flatlaf/3.8/flatlaf-3.8.jar",
                    "8d8489dee6b9512a669be7670fd2d010f6a7dcfb23b622329ce3c61f8529e76b"),
            new Bibliotheque("flatlaf-extras.jar", "com/formdev/flatlaf-extras/3.8/flatlaf-extras-3.8.jar",
                    "37b86588d190bfcc669b4bf2f038aaf17eb6a31bcb2eb6303ac6637604db5b03"),
            new Bibliotheque("flatlaf-fonts-inter.jar", "com/formdev/flatlaf-fonts-inter/4.1/flatlaf-fonts-inter-4.1.jar",
                    "053f7274d6489900e53d4ad397323440428733a41b7fe2f642daf3feb7c730e8"),
            new Bibliotheque("jsvg.jar", "com/github/weisj/jsvg/2.2.0/jsvg-2.2.0.jar",
                    "abc17a201f9cba7f690f1f68e9c0e9dacf225a8727922226b2b480c0d11c99e9"),
            new Bibliotheque("h2.jar", "com/h2database/h2/2.4.240/h2-2.4.240.jar",
                    "29b70e427cc1c40cdc376283adbb0cc62853073797bb5fe5761f81fe73d57ce0"),
            new Bibliotheque("qrcodegen.jar", "io/nayuki/qrcodegen/1.8.0/qrcodegen-1.8.0.jar",
                    "1d1aef3caea19387e7dd8034835054bab83db57a02b69cfc6dbc849746f0be21"));

    static final String DEPOT = "https://repo1.maven.org/maven2/";
    static final String CLASSE_PRINCIPALE = "bourse.gui.Lanceur";
    static final String VERSION = "2.0";

    /** Modules du JDK embarqués dans l'application autonome (ceux absents du JDK courant sont ignorés). */
    static final List<String> MODULES = List.of(
            "java.base", "java.desktop", "java.logging", "java.management", "java.naming", "java.prefs",
            "java.rmi", "java.sql", "jdk.httpserver", "jdk.net", "jdk.unsupported", "jdk.charsets",
            "jdk.localedata", "jdk.crypto.ec");

    static final Path RACINE = Path.of("").toAbsolutePath();
    static final Path LIB = RACINE.resolve("lib");
    static final Path SORTIE = RACINE.resolve("out");
    static final Path JAR = RACINE.resolve("bourse.jar");
    static final Path DIST = RACINE.resolve("dist");
    static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    static final boolean WINDOWS = OS.startsWith("win");
    static final boolean MAC = OS.contains("mac");

    public static void main(String[] args) {
        String commande = args.length == 0 ? "construire" : args[0].toLowerCase(Locale.ROOT);
        try {
            verifierEnvironnement();
            switch (commande) {
                case "construire" -> {
                    bibliotheques();
                    construire(false);
                }
                case "forcer" -> {
                    bibliotheques();
                    construire(true);
                }
                case "paquet" -> {
                    bibliotheques();
                    construire(false);
                    paquet();
                }
                case "reinitialiser" -> reinitialiser();
                case "aide", "-h", "--help" -> aide();
                default -> {
                    System.err.println("Commande inconnue : " + args[0]);
                    aide();
                    System.exit(2);
                }
            }
        } catch (Echec e) {
            System.err.println();
            System.err.println("Erreur : " + e.getMessage());
            System.exit(1);
        } catch (IOException | InterruptedException e) {
            System.err.println();
            System.err.println("Erreur : " + e);
            System.exit(1);
        }
    }

    /** Erreur expliquée à l'utilisateur, sans pile d'appels. */
    static final class Echec extends Exception {
        Echec(String message) {
            super(message);
        }
    }

    static void aide() {
        System.out.println("""
                Construction de Cotalis (Windows, Linux, macOS)
                  java outils/Construire.java                bibliothèques + bourse.jar si besoin
                  java outils/Construire.java forcer         recompile tout
                  java outils/Construire.java paquet         application autonome, Java inclus (dist/)
                  java outils/Construire.java reinitialiser  efface la base (donnees/)""");
    }

    static void verifierEnvironnement() throws Echec {
        if (!Files.isDirectory(RACINE.resolve("src/main/java/bourse"))) {
            throw new Echec("lancez ce programme depuis le dossier du projet Cotalis (celui qui contient src/ et lib/).");
        }
        if (Runtime.version().feature() < 17) {
            throw new Echec("Java " + Runtime.version().feature() + " détecté : Cotalis demande Java 17 ou plus récent.");
        }
    }

    // ------------------------------------------------------------------ bibliothèques

    /** Télécharge depuis Maven Central les bibliothèques absentes ou abîmées, en vérifiant leur empreinte. */
    static void bibliotheques() throws IOException, InterruptedException, Echec {
        List<Bibliotheque> manquantes = new ArrayList<>();
        for (Bibliotheque b : BIBLIOTHEQUES) {
            Path f = LIB.resolve(b.fichier());
            if (!Files.isRegularFile(f) || !b.sha256().equals(sha256(Files.readAllBytes(f)))) {
                manquantes.add(b);
            }
        }
        if (manquantes.isEmpty()) {
            return;
        }
        Files.createDirectories(LIB);
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15)).build();
        for (Bibliotheque b : manquantes) {
            System.out.println("Téléchargement de " + b.fichier() + "...");
            byte[] octets;
            try {
                HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(DEPOT + b.chemin()))
                        .timeout(Duration.ofMinutes(2)).build(), HttpResponse.BodyHandlers.ofByteArray());
                if (r.statusCode() != 200) {
                    throw new IOException("réponse HTTP " + r.statusCode());
                }
                octets = r.body();
            } catch (IOException e) {
                throw new Echec("impossible de télécharger " + b.fichier() + " (" + e.getMessage() + ").\n"
                        + "Sans Internet, copiez les fichiers du dossier lib/ depuis une autre copie du projet.");
            }
            if (!b.sha256().equals(sha256(octets))) {
                throw new Echec(b.fichier() + " téléchargé ne correspond pas à l'empreinte attendue : fichier refusé.");
            }
            Path temporaire = LIB.resolve(b.fichier() + ".part");
            Files.write(temporaire, octets);
            Files.move(temporaire, LIB.resolve(b.fichier()), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String sha256(byte[] octets) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(octets));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ compilation

    /** Compile et assemble bourse.jar si une source, une ressource ou une bibliothèque est plus récente. */
    static void construire(boolean forcer) throws IOException, Echec {
        if (!forcer && Files.isRegularFile(JAR)) {
            long jar = Files.getLastModifiedTime(JAR).toMillis();
            if (plusRecent(RACINE.resolve("src/main")) <= jar && plusRecent(LIB) <= jar) {
                return; // à jour
            }
        }
        ToolProvider javac = ToolProvider.findFirst("javac").orElseThrow(() -> new Echec(
                "compilateur Java introuvable : installez un JDK 17 ou plus récent (pas seulement un JRE),\n"
                        + "par exemple Eclipse Temurin (https://adoptium.net)."));
        ToolProvider outilJar = ToolProvider.findFirst("jar").orElseThrow(() -> new Echec("outil jar introuvable dans ce JDK."));

        System.out.println("Compilation de Cotalis...");
        supprimer(SORTIE);
        Path classes = SORTIE.resolve("classes");
        Files.createDirectories(classes);
        List<String> sources;
        try (Stream<Path> s = Files.walk(RACINE.resolve("src/main/java"))) {
            sources = s.filter(p -> p.toString().endsWith(".java")).map(Path::toString).sorted().toList();
        }
        String classpath = BIBLIOTHEQUES.stream().map(b -> LIB.resolve(b.fichier()).toString())
                .collect(Collectors.joining(java.io.File.pathSeparator));
        List<String> options = new ArrayList<>(List.of("-encoding", "UTF-8", "--release", "17", "-nowarn",
                "-cp", classpath, "-d", classes.toString()));
        options.addAll(sources);
        executer(javac, options, "la compilation a échoué (voir les messages ci-dessus).");

        copier(RACINE.resolve("src/main/resources"), classes);
        String cheminClasses = BIBLIOTHEQUES.stream().map(b -> "lib/" + b.fichier()).collect(Collectors.joining(" "));
        Path manifeste = SORTIE.resolve("MANIFEST.MF");
        // Add-Opens : nom d'application sous X11 (ignoré sur les autres systèmes).
        Files.writeString(manifeste, "Main-Class: " + CLASSE_PRINCIPALE + "\n"
                + "Class-Path: " + cheminClasses + "\n"
                + "Add-Opens: java.desktop/sun.awt.X11\n"
                + "Implementation-Title: Cotalis\nImplementation-Version: " + VERSION + "\n", StandardCharsets.UTF_8);
        Path temporaire = RACINE.resolve("bourse.jar.part");
        Files.deleteIfExists(temporaire);
        executer(outilJar, List.of("--create", "--file", temporaire.toString(), "--manifest", manifeste.toString(),
                "-C", classes.toString(), "."), "l'assemblage de bourse.jar a échoué.");
        Files.move(temporaire, JAR, StandardCopyOption.REPLACE_EXISTING);
        System.out.println("bourse.jar prêt (" + sources.size() + " fichiers sources).");
    }

    static long plusRecent(Path dossier) throws IOException {
        if (!Files.isDirectory(dossier)) {
            return 0;
        }
        try (Stream<Path> s = Files.walk(dossier)) {
            return s.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.getLastModifiedTime(p).toMillis();
                } catch (IOException e) {
                    return Long.MAX_VALUE; // illisible : on recompile par prudence
                }
            }).max().orElse(0);
        }
    }

    static void executer(ToolProvider outil, List<String> arguments, String messageEchec) throws Echec {
        PrintWriter out = new PrintWriter(System.out, true);
        PrintWriter err = new PrintWriter(System.err, true);
        int code = outil.run(out, err, arguments.toArray(String[]::new));
        if (code != 0) {
            throw new Echec(messageEchec);
        }
    }

    // ------------------------------------------------------------------ application autonome

    /**
     * Application autonome pour le système courant, avec son propre Java (jpackage) :
     * dist/Cotalis/ et une archive prête à partager. Pas besoin d'installer Java pour
     * l'utiliser. À lancer sur chaque système visé : jpackage ne fait pas de compilation croisée.
     */
    static void paquet() throws IOException, InterruptedException, Echec {
        ToolProvider jpackage = ToolProvider.findFirst("jpackage").orElseThrow(() -> new Echec(
                "jpackage introuvable : il fait partie des JDK 17 et plus récents."));
        Path travail = SORTIE.resolve("paquet");
        supprimer(travail);
        Path entree = travail.resolve("entree");
        Files.createDirectories(entree.resolve("lib"));
        Files.copy(JAR, entree.resolve("bourse.jar"));
        for (Bibliotheque b : BIBLIOTHEQUES) {
            Files.copy(LIB.resolve(b.fichier()), entree.resolve("lib").resolve(b.fichier()));
        }

        // Second lanceur, avec console : le serveur seul (« Cotalis-serveur »).
        Path lanceurServeur = travail.resolve("serveur.properties");
        Files.writeString(lanceurServeur, "arguments=serveur\nwin-console=true\n", StandardCharsets.UTF_8);

        Path image = DIST.resolve(MAC ? "Cotalis.app" : "Cotalis");
        supprimer(image);
        Files.createDirectories(DIST);

        java.util.Set<String> disponibles = ModuleFinder.ofSystem().findAll().stream()
                .map(r -> r.descriptor().name()).collect(Collectors.toSet());
        String modules = MODULES.stream().filter(disponibles::contains).collect(Collectors.joining(","));

        List<String> options = new ArrayList<>(List.of(
                "--type", "app-image", "--name", "Cotalis", "--app-version", VERSION, "--vendor", "Cotalis",
                "--description", "Simulation boursière distribuée",
                "--input", entree.toString(), "--main-jar", "bourse.jar", "--main-class", CLASSE_PRINCIPALE,
                "--dest", DIST.toString(), "--add-modules", modules,
                // keytool reste dans l'image (certificat HTTPS) : pas de --strip-native-commands.
                "--jlink-options", "--strip-debug --no-man-pages --no-header-files --include-locales=fr,en",
                "--java-options", "-Dfile.encoding=UTF-8",
                "--add-launcher", "Cotalis-serveur=" + lanceurServeur));
        if (!WINDOWS && !MAC) {
            options.addAll(List.of("--java-options", "-Dawt.useSystemAAFontSettings=lcd"));
        }
        Path icone = icone(travail);
        if (icone != null) {
            options.addAll(List.of("--icon", icone.toString()));
        }
        System.out.println("Création de l'application autonome (Java inclus)...");
        executer(jpackage, options, "jpackage a échoué (voir les messages ci-dessus).");

        if (!WINDOWS && !MAC) {
            // Gestionnaires de fenêtres en mosaïque : la variable doit être posée avant le démarrage de Java.
            Path script = image.resolve("Cotalis.sh");
            Files.writeString(script, """
                    #!/bin/sh
                    # Lance Cotalis ; la variable évite des fenêtres vides sous Hyprland, Sway, i3...
                    export _JAVA_AWT_WM_NONREPARENTING=1
                    exec "$(dirname "$(readlink -f "$0")")/bin/Cotalis" "$@"
                    """, StandardCharsets.UTF_8);
            script.toFile().setExecutable(true, false);
        }
        Path archive = archiver(image);
        System.out.println();
        System.out.println("Application autonome prête : " + RACINE.relativize(image));
        System.out.println("  Lancer      : " + (WINDOWS ? "Cotalis.exe" : MAC ? "Cotalis.app" : "bin/Cotalis (ou Cotalis.sh)"));
        System.out.println("  Serveur seul: " + (WINDOWS ? "Cotalis-serveur.exe" : "bin/Cotalis-serveur"));
        System.out.println("  À partager  : " + RACINE.relativize(archive) + " (" + Files.size(archive) / (1024 * 1024) + " Mo)");
    }

    /** Icône de l'application : .ico construit à partir des PNG sous Windows, PNG sous Linux. */
    static Path icone(Path travail) throws IOException {
        Path png = RACINE.resolve("branding/png");
        if (MAC || !Files.isDirectory(png)) {
            return null; // macOS demande un .icns : icône par défaut
        }
        if (!WINDOWS) {
            Path p = png.resolve("cotalis-icone-256.png");
            return Files.isRegularFile(p) ? p : null;
        }
        List<byte[]> images = new ArrayList<>();
        List<Integer> tailles = new ArrayList<>();
        for (int t : new int[]{16, 24, 32, 48, 64, 128, 256}) {
            Path p = png.resolve("cotalis-icone-" + t + ".png");
            if (Files.isRegularFile(p)) {
                images.add(Files.readAllBytes(p));
                tailles.add(t);
            }
        }
        if (images.isEmpty()) {
            return null;
        }
        // Format ICO : en-tête, une entrée de 16 octets par image, puis les PNG tels quels.
        ByteArrayOutputStream ico = new ByteArrayOutputStream();
        ByteBuffer entete = ByteBuffer.allocate(6 + 16 * images.size()).order(ByteOrder.LITTLE_ENDIAN);
        entete.putShort((short) 0).putShort((short) 1).putShort((short) images.size());
        int decalage = 6 + 16 * images.size();
        for (int i = 0; i < images.size(); i++) {
            int t = tailles.get(i);
            entete.put((byte) (t >= 256 ? 0 : t)).put((byte) (t >= 256 ? 0 : t)).put((byte) 0).put((byte) 0)
                    .putShort((short) 1).putShort((short) 32).putInt(images.get(i).length).putInt(decalage);
            decalage += images.get(i).length;
        }
        ico.write(entete.array());
        for (byte[] b : images) {
            ico.write(b);
        }
        Path f = travail.resolve("cotalis.ico");
        Files.write(f, ico.toByteArray());
        return f;
    }

    /** Archive à partager : .zip sous Windows et macOS, .tar.gz sous Linux (garde les droits d'exécution). */
    static Path archiver(Path image) throws IOException, InterruptedException, Echec {
        String systeme = WINDOWS ? "windows" : MAC ? "macos" : "linux";
        String arch = System.getProperty("os.arch", "").replace("amd64", "x64");
        String base = "Cotalis-" + VERSION + "-" + systeme + "-" + arch;
        if (!WINDOWS && !MAC) {
            Path archive = DIST.resolve(base + ".tar.gz");
            Files.deleteIfExists(archive);
            Process p = new ProcessBuilder("tar", "-czf", archive.toString(), "-C", DIST.toString(),
                    image.getFileName().toString()).inheritIO().start();
            if (p.waitFor() != 0) {
                throw new Echec("création de l'archive impossible (tar).");
            }
            return archive;
        }
        Path archive = DIST.resolve(base + ".zip");
        Files.deleteIfExists(archive);
        try (OutputStream o = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(o);
             Stream<Path> fichiers = Files.walk(image)) {
            for (Path f : (Iterable<Path>) fichiers.filter(Files::isRegularFile)::iterator) {
                zip.putNextEntry(new ZipEntry(DIST.relativize(f).toString().replace('\\', '/')));
                Files.copy(f, zip);
                zip.closeEntry();
            }
        }
        return archive;
    }

    // ------------------------------------------------------------------ données

    static void reinitialiser() throws IOException {
        Path donnees = RACINE.resolve("donnees");
        int effaces = 0;
        for (String f : new String[]{"cotalis.mv.db", "cotalis.trace.db", "cotalis.lock.db"}) {
            if (Files.deleteIfExists(donnees.resolve(f))) {
                effaces++;
            }
        }
        System.out.println(effaces > 0
                ? "Base de données effacée : les comptes de démonstration seront recréés au prochain démarrage."
                : "Aucune base à effacer dans " + RACINE.relativize(donnees) + ".");
    }

    // ------------------------------------------------------------------ fichiers

    static void copier(Path source, Path cible) throws IOException {
        if (!Files.isDirectory(source)) {
            return;
        }
        try (Stream<Path> s = Files.walk(source)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path d = cible.resolve(source.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(d);
                } else {
                    Files.copy(p, d, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    static void supprimer(Path dossier) throws IOException {
        if (!Files.exists(dossier)) {
            return;
        }
        Files.walkFileTree(dossier, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
