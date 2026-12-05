package bourse.web;

import bourse.serveur.Action;
import bourse.serveur.Banque;
import bourse.serveur.Marche;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Interface web : API JSON et flux en direct")
class ServeurWebTest {

    private Marche marche;
    private Banque banque;
    private ServeurWeb web;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void demarrer() throws Exception {
        marche = new Marche(60_000, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa \"Technologies\"", 100, 0.01, 1_000_000));
        banque = new Banque("BanqueTest", marche, 0.002, 1.5);
        banque.ouvrirCompte("alice", "Alice Martin", "secret", 10_000);
        web = ServeurWeb.demarrer(0, marche, List.of(banque));
    }

    @AfterEach
    void arreter() throws Exception {
        web.arreter();
        marche.arreter();
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    private URI uri(String chemin) {
        return URI.create("http://127.0.0.1:" + web.port() + chemin);
    }

    private HttpResponse<String> get(String chemin, String jeton) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(uri(chemin)).timeout(Duration.ofSeconds(5));
        if (jeton != null) {
            r.header("Authorization", "Bearer " + jeton);
        }
        return http.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String chemin, String jeton, String formulaire) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(uri(chemin)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(formulaire));
        if (jeton != null) {
            r.header("Authorization", "Bearer " + jeton);
        }
        return http.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String jeton(String json) {
        Matcher m = Pattern.compile("\"jeton\":\"([^\"]+)\"").matcher(json);
        assertTrue(m.find(), json);
        return m.group(1);
    }

    @Test
    @DisplayName("Connexion, ordre, compte : le parcours d'un client depuis un navigateur")
    void parcoursClient() throws Exception {
        HttpResponse<String> refus = post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=faux");
        assertEquals(400, refus.statusCode());
        assertTrue(refus.body().contains("incorrect"));

        String jeton = jeton(post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret").body());
        HttpResponse<String> ordre = post("/api/ordre", jeton, "code=NEXA&sens=ACHAT&quantite=5&portefeuille=");
        assertEquals(200, ordre.statusCode(), ordre.body());
        assertTrue(ordre.body().contains("\"quantite\":5"));

        HttpResponse<String> compte = get("/api/compte", jeton);
        assertEquals(200, compte.statusCode());
        assertTrue(compte.body().contains("\"code\":\"NEXA\""));
        assertTrue(compte.body().contains("Nexa \\\"Technologies\\\""), "les guillemets doivent être échappés");

        HttpResponse<String> vente = post("/api/ordre", jeton, "code=NEXA&sens=VENTE&quantite=50");
        assertEquals(400, vente.statusCode());
        assertTrue(vente.body().contains("Titres insuffisants"));

        assertEquals(200, post("/api/deconnexion", jeton, "").statusCode());
        assertEquals(401, get("/api/compte", jeton).statusCode());
    }

    @Test
    @DisplayName("Les routes privées exigent une session ; les fichiers hors du dossier web sont refusés")
    void securite() throws Exception {
        assertEquals(401, get("/api/compte", null).statusCode());
        assertEquals(401, post("/api/ordre", "inventé", "code=NEXA&sens=ACHAT&quantite=1").statusCode());
        assertEquals(404, get("/../bourse/serveur/Banque.class", null).statusCode());
        HttpResponse<String> index = get("/", null);
        assertEquals(200, index.statusCode());
        assertTrue(index.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        assertTrue(get("/api/titres", null).body().contains("\"code\":\"NEXA\""));
    }

    @Test
    @DisplayName("Ouverture d'un compte en ligne, avec connexion immédiate")
    void inscription() throws Exception {
        HttpResponse<String> r = post("/api/inscription", null, "banque=BanqueTest&identifiant=ines&nom=In%C3%A8s+Robert&motDePasse=abcdef");
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("Inès Robert"));
        assertTrue(get("/api/compte", jeton(r.body())).body().contains("\"liquidites\":10000"));
        assertEquals(400, post("/api/inscription", null, "banque=BanqueTest&identifiant=ines&nom=X&motDePasse=abcd").statusCode());
    }

    @Test
    @DisplayName("Le flux en direct envoie les cours et le compte dès la connexion")
    void flux() throws Exception {
        String jeton = jeton(post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret").body());
        HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(uri("/api/flux?jeton=" + jeton)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        assertEquals("text/event-stream; charset=utf-8", r.headers().firstValue("Content-Type").orElse(""));
        boolean cours = false;
        boolean compte = false;
        try (BufferedReader lecteur = new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8))) {
            for (int i = 0; i < 20 && !(cours && compte); i++) {
                String ligne = lecteur.readLine();
                cours |= "event: cours".equals(ligne);
                compte |= "event: compte".equals(ligne);
            }
        }
        assertTrue(cours, "événement cours attendu");
        assertTrue(compte, "événement compte attendu");
    }

    @Test
    @DisplayName("En-têtes de sécurité : CSP stricte, pas d'encadrement, pas de référent")
    void entetesSecurite() throws Exception {
        for (String chemin : List.of("/", "/api/info")) {
            HttpResponse<String> r = get(chemin, null);
            String csp = r.headers().firstValue("Content-Security-Policy").orElse("");
            assertTrue(csp.contains("script-src 'self'") && csp.contains("frame-ancestors 'none'"), csp);
            assertEquals("DENY", r.headers().firstValue("X-Frame-Options").orElse(""));
            assertEquals("no-referrer", r.headers().firstValue("Referrer-Policy").orElse(""));
            assertEquals("nosniff", r.headers().firstValue("X-Content-Type-Options").orElse(""));
        }
        String page = get("/", null).body();
        assertFalse(Pattern.compile("<script>(?!</script>)").matcher(page).find(), "aucun script en ligne (bloqué par la CSP)");
    }

    @Test
    @DisplayName("Après 5 mots de passe faux, même le bon est refusé un moment")
    void limitationTentatives() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertEquals(400, post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=faux" + i).statusCode());
        }
        HttpResponse<String> r = post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret");
        assertEquals(400, r.statusCode());
        assertTrue(r.body().contains("Trop de tentatives"), r.body());
    }

    @Test
    @DisplayName("Ordre à cours limité par le web : placé, visible dans le compte, puis annulé")
    void ordreLimite() throws Exception {
        String jeton = jeton(post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret").body());
        HttpResponse<String> r = post("/api/ordre", jeton, "code=NEXA&sens=ACHAT&quantite=3&portefeuille=&type=LIMITE&prix=50");
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("\"enAttente\":true"), r.body());
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(r.body());
        assertTrue(m.find(), r.body());
        String id = m.group(1);
        assertTrue(get("/api/compte", jeton).body().contains("\"type\":\"LIMITE\""));

        assertEquals(400, post("/api/ordre", jeton, "code=NEXA&sens=ACHAT&quantite=3&type=BIDON&prix=50").statusCode());
        assertEquals(400, post("/api/ordre", jeton, "code=NEXA&sens=ACHAT&quantite=3&type=STOP&prix=-1").statusCode());

        HttpResponse<String> annule = post("/api/annuler", jeton, "id=" + id);
        assertEquals(200, annule.statusCode(), annule.body());
        assertTrue(annule.body().contains("\"ordres\":[]"), annule.body());
        assertTrue(get("/api/historique", jeton).body().contains("Ordre #" + id + " annul"));
    }

    @Test
    @DisplayName("Évolution de la valeur, et 401 dès que la session est close")
    void evolutionEtFinDeSession() throws Exception {
        String jeton = jeton(post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret").body());
        HttpResponse<String> ev = get("/api/evolution", jeton);
        assertEquals(200, ev.statusCode(), ev.body());
        assertTrue(ev.body().contains("\"instants\":[") && ev.body().contains("\"valeurs\":["), ev.body());

        assertEquals(200, post("/api/deconnexion", jeton, "").statusCode());
        assertEquals(401, get("/api/compte", jeton).statusCode());
        assertEquals(401, get("/api/evolution", jeton).statusCode());
    }

    @Test
    @DisplayName("HTTPS : certificat auto-signé créé puis réutilisé, HTTP redirigé en mode obligatoire")
    void https(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dossier) throws Exception {
        Certificat c = Certificat.preparer(dossier, "127.0.0.1");
        assertTrue(c.nouveau());
        Certificat relu = Certificat.preparer(dossier, "127.0.0.1");
        assertFalse(relu.nouveau(), "le certificat existant est réutilisé");
        assertEquals(c.empreinte(), relu.empreinte());
        assertTrue(Certificat.preparer(dossier, "10.1.2.3").nouveau(), "nouvelle adresse : nouveau certificat");
        assertTrue(java.nio.file.Files.readString(dossier.resolve("cotalis-web.cle")).length() >= 24);

        Certificat actuel = Certificat.preparer(dossier, "127.0.0.1");
        assertFalse(actuel.nouveau(), "le certificat d'une adresse du réseau couvre aussi 127.0.0.1");
        int port = web.activerHttps(0, actuel.contexte(), true);
        javax.net.ssl.TrustManagerFactory tmf = javax.net.ssl.TrustManagerFactory.getInstance(
                javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        java.security.KeyStore confiance = java.security.KeyStore.getInstance("PKCS12");
        confiance.load(null, null);
        try (var in = java.nio.file.Files.newInputStream(dossier.resolve("cotalis-web.p12"))) {
            java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
            ks.load(in, java.nio.file.Files.readString(dossier.resolve("cotalis-web.cle")).trim().toCharArray());
            confiance.setCertificateEntry("cotalis", ks.getCertificate("cotalis"));
        }
        tmf.init(confiance);
        javax.net.ssl.SSLContext ssl = javax.net.ssl.SSLContext.getInstance("TLS");
        ssl.init(null, tmf.getTrustManagers(), null);
        HttpClient client = HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(5)).build();

        // Le certificat couvre 127.0.0.1 (SAN) : la vérification d'hôte standard passe.
        HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + port + "/api/info")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("BanqueTest"));

        HttpResponse<String> redirection = get("/api/info?x=1", null);
        assertEquals(308, redirection.statusCode());
        assertEquals("https://127.0.0.1:" + port + "/api/info?x=1", redirection.headers().firstValue("Location").orElse(""));
    }
}
