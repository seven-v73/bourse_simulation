package bourse.web;

import bourse.commun.ParametresGestion;
import bourse.serveur.Action;
import bourse.serveur.Administration;
import bourse.serveur.Banque;
import bourse.serveur.Marche;
import bourse.serveur.Reglages;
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
    private Banque nord;
    private Administration admin;
    private ServeurWeb web;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void demarrer() throws Exception {
        demarrer(60_000);
    }

    /** Environnement complet : deux banques reliées, une administration, le serveur web. */
    private void demarrer(long periodeMs) throws Exception {
        marche = new Marche(periodeMs, 60);
        marche.ajouterTitre(new Action("NEXA", "Nexa \"Technologies\"", 100, 0.01, 1_000_000));
        banque = new Banque("BanqueTest", marche, 0.002, 1.5);
        nord = new Banque("BanqueNord", marche, 0.002, 1.5);
        banque.accorderDecouvertMaximum(2_000);
        nord.accorderDecouvertMaximum(2_000);
        Banque.relier(List.of(banque, nord));
        Reglages reglages = new Reglages();
        reglages.modifier(new ParametresGestion(1, 15, 50_000));
        banque.utiliser(reglages);
        nord.utiliser(reglages);
        banque.ouvrirCompte("alice", "Alice Martin", "secret", 10_000);
        nord.ouvrirCompte("bob", "Bob Durand", "secret-bob", 500);
        admin = new Administration(List.of(banque, nord), marche, reglages, List.of(), "admin-secret", 0);
        web = ServeurWeb.demarrer(0, marche, List.of(banque, nord));
        web.utiliserAdministration(admin);
    }

    @AfterEach
    void arreter() throws Exception {
        web.arreter();
        banque.arreter();
        nord.arreter();
        marche.arreter();
        UnicastRemoteObject.unexportObject(admin, true);
        UnicastRemoteObject.unexportObject(banque, true);
        UnicastRemoteObject.unexportObject(nord, true);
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

    private String connecter(String banqueNom, String identifiant, String motDePasse) throws Exception {
        HttpResponse<String> r = post("/api/connexion", null,
                "banque=" + banqueNom + "&identifiant=" + identifiant + "&motDePasse=" + motDePasse);
        assertEquals(200, r.statusCode(), r.body());
        return jeton(r.body());
    }

    private String connecterAdmin() throws Exception {
        HttpResponse<String> r = post("/api/admin/connexion", null, "motDePasse=admin-secret");
        assertEquals(200, r.statusCode(), r.body());
        return jeton(r.body());
    }

    @Test
    @DisplayName("Virement entre banques : débit, crédit, message reçu puis marqué comme lu")
    void virementEtMessages() throws Exception {
        String a = connecter("BanqueTest", "alice", "secret");
        HttpResponse<String> banques = get("/api/banques", a);
        assertEquals(200, banques.statusCode(), banques.body());
        assertTrue(banques.body().contains("\"BanqueNord\""), banques.body());

        HttpResponse<String> v = post("/api/virement", a, "banque=BanqueNord&identifiant=bob&montant=300&motif=Loyer");
        assertEquals(200, v.statusCode(), v.body());
        assertTrue(v.body().contains("\"liquidites\":9700"), v.body());
        assertEquals(400, post("/api/virement", a, "banque=BanqueNord&identifiant=inconnu&montant=10").statusCode());
        assertEquals(400, post("/api/virement", a, "banque=BanqueNord&identifiant=bob&montant=abc").statusCode());
        assertEquals(401, post("/api/virement", null, "banque=BanqueNord&identifiant=bob&montant=10").statusCode());

        String b = connecter("BanqueNord", "bob", "secret-bob");
        HttpResponse<String> compte = get("/api/compte", b);
        assertTrue(compte.body().contains("\"liquidites\":800"), compte.body());
        assertTrue(compte.body().contains("\"messagesNonLus\":1"), compte.body());
        assertTrue(compte.body().contains("\"date\":{\"pas\""), "date simulée dans l'état du compte");
        HttpResponse<String> messages = get("/api/messages", b);
        assertEquals(200, messages.statusCode(), messages.body());
        assertTrue(messages.body().contains("\"nature\":\"VIREMENT_RECU\"") && messages.body().contains("\"lu\":false"),
                messages.body());
        assertEquals(200, post("/api/messages/lus", b, "").statusCode());
        assertTrue(get("/api/compte", b).body().contains("\"messagesNonLus\":0"));
        assertFalse(get("/api/messages", b).body().contains("\"lu\":false"));

        HttpResponse<String> consultation = get("/api/consultation", a);
        assertEquals(200, consultation.statusCode(), consultation.body());
        assertTrue(consultation.body().contains("Virement") && consultation.body().contains("\"operations\":["),
                consultation.body());
    }

    @Test
    @DisplayName("Profil de gestion : découvert borné par la banque, virement automatique enregistré")
    void profil() throws Exception {
        String a = connecter("BanqueTest", "alice", "secret");
        HttpResponse<String> lu = get("/api/profil", a);
        assertEquals(200, lu.statusCode(), lu.body());
        assertTrue(lu.body().contains("\"decouvertMaximum\":2000"), lu.body());

        HttpResponse<String> trop = post("/api/profil", a, "decouvertAutorise=5000");
        assertEquals(400, trop.statusCode(), trop.body());
        HttpResponse<String> ok = post("/api/profil", a,
                "decouvertAutorise=1500&virementAutomatique=oui&seuilBas=800&montantCible=3000&portefeuilleSource=Principal");
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(ok.body().contains("\"decouvertAutorise\":1500"), ok.body());
        assertTrue(ok.body().contains("\"virementAutomatique\":true"), ok.body());
        assertTrue(ok.body().contains("\"disponible\":11500"), ok.body());

        // Le découvert autorise un retrait au-delà des liquidités : le compte devient débiteur.
        HttpResponse<String> retrait = post("/api/retrait", a, "montant=10500");
        assertEquals(200, retrait.statusCode(), retrait.body());
        assertTrue(retrait.body().contains("\"liquidites\":-500"), retrait.body());
    }

    @Test
    @DisplayName("Ordre à terme : engagement visible dans le compte, composantes du portefeuille")
    void ordreATermeEtComposantes() throws Exception {
        String a = connecter("BanqueTest", "alice", "secret");
        HttpResponse<String> terme = post("/api/ordre", a, "code=NEXA&sens=ACHAT&quantite=4&portefeuille=Principal&type=TERME");
        assertEquals(200, terme.statusCode(), terme.body());
        assertTrue(terme.body().contains("\"aTerme\":true") && terme.body().contains("\"echeanceLibelle\""), terme.body());
        assertTrue(get("/api/compte", a).body().contains("\"engagements\":[{\"id\""));

        assertEquals(200, post("/api/ordre", a, "code=NEXA&sens=ACHAT&quantite=5&portefeuille=Principal").statusCode());
        HttpResponse<String> c = get("/api/composantes", a);
        assertEquals(200, c.statusCode(), c.body());
        assertTrue(c.body().contains("\"pasFin\"") && c.body().contains("\"code\":\"NEXA\"")
                && c.body().contains("\"cours\":["), c.body());
        assertTrue(get("/api/calendrier", null).body().contains("\"libelle\""));
    }

    @Test
    @DisplayName("Clôture : mot de passe exigé, puis la session est close")
    void cloture() throws Exception {
        String a = connecter("BanqueTest", "alice", "secret");
        HttpResponse<String> refus = post("/api/cloture", a, "motDePasse=faux");
        assertEquals(400, refus.statusCode());
        assertTrue(refus.body().contains("Mot de passe incorrect"), refus.body());
        HttpResponse<String> ok = post("/api/cloture", a, "motDePasse=secret");
        assertEquals(200, ok.statusCode(), ok.body());
        assertEquals(401, get("/api/compte", a).statusCode());
        assertEquals(400, post("/api/connexion", null, "banque=BanqueTest&identifiant=alice&motDePasse=secret").statusCode());
    }

    @Test
    @DisplayName("Administration : mot de passe refusé puis accepté, session distincte des clients")
    void administration() throws Exception {
        HttpResponse<String> refus = post("/api/admin/connexion", null, "motDePasse=faux");
        assertEquals(400, refus.statusCode(), refus.body());
        assertEquals(401, get("/api/admin/comptes", null).statusCode());
        String client = connecter("BanqueTest", "alice", "secret");
        assertEquals(401, get("/api/admin/comptes", client).statusCode(), "un jeton client n'ouvre pas l'administration");

        String jeton = connecterAdmin();
        HttpResponse<String> comptes = get("/api/admin/comptes", jeton);
        assertEquals(200, comptes.statusCode(), comptes.body());
        assertTrue(comptes.body().contains("\"identifiant\":\"alice\"") && comptes.body().contains("\"identifiant\":\"bob\""),
                comptes.body());

        HttpResponse<String> regles = post("/api/admin/parametres", jeton, "joursDecouvertMax=4&joursInactivite=7&seuilInactivite=20000");
        assertEquals(200, regles.statusCode(), regles.body());
        assertTrue(get("/api/admin/parametres", jeton).body().contains("\"joursDecouvertMax\":4"));
        assertEquals(400, post("/api/admin/parametres", jeton, "joursDecouvertMax=0").statusCode());

        HttpResponse<String> fermeture = post("/api/admin/fermer", jeton, "banque=BanqueTest&identifiant=alice");
        assertEquals(400, fermeture.statusCode(), "un compte créditeur ne peut pas être fermé");
        assertTrue(fermeture.body().contains("pas débiteur"), fermeture.body());
        assertEquals(200, post("/api/admin/fermer-negatifs", jeton, "").statusCode());

        HttpResponse<String> journal = get("/api/admin/journal", jeton);
        assertEquals(200, journal.statusCode(), journal.body());
        assertTrue(journal.body().contains("\"type\":\"CONNEXION\""), journal.body());
        assertFalse(journal.body().contains(client), "le journal ne montre jamais un jeton de session");
        assertEquals(200, get("/api/admin/espace", jeton).statusCode());
        assertEquals(200, get("/api/admin/robots", jeton).statusCode());
        assertEquals(400, post("/api/admin/robot", jeton, "nom=Inconnu&actif=non").statusCode());
        assertTrue(get("/api/admin/calendrier", jeton).body().contains("\"pas\""));

        assertEquals(200, post("/api/admin/deconnexion", jeton, "").statusCode());
        assertEquals(401, get("/api/admin/comptes", jeton).statusCode());
    }

    @Test
    @DisplayName("Administration : fermeture d'un compte négatif depuis N jours")
    void fermetureCompteNegatif() throws Exception {
        arreter();
        demarrer(40); // un jour de bourse toutes les 40 ms
        String a = connecter("BanqueTest", "alice", "secret");
        assertEquals(200, post("/api/profil", a, "decouvertAutorise=2000").statusCode());
        assertEquals(200, post("/api/retrait", a, "montant=10500").statusCode());
        bourse.espace.EspaceTuples espace = new bourse.espace.EspaceTuples();
        marche.utiliserEspace(espace);
        marche.demarrer();
        banque.demarrerGestionnaire(espace); // le gestionnaire compte les jours débiteurs
        long fin = System.currentTimeMillis() + 5_000;
        while (!get("/api/compte", a).body().matches("(?s).*\"joursDebiteur\":[1-9].*") && System.currentTimeMillis() < fin) {
            Thread.sleep(50);
        }
        String jeton = connecterAdmin();
        assertTrue(get("/api/admin/comptes", jeton).body().contains("\"fermable\":true"));
        HttpResponse<String> r = post("/api/admin/fermer", jeton, "banque=BanqueTest&identifiant=alice");
        assertEquals(200, r.statusCode(), r.body());
        assertEquals(401, get("/api/compte", a).statusCode(), "la session du compte fermé est close");
        assertTrue(get("/api/admin/comptes", jeton).body().contains("\"clos\":true"));
        espace.arreter();
    }

    @Test
    @DisplayName("Administration : essais limités par appareil, 503 sans administration")
    void administrationLimiteeOuAbsente() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertEquals(400, post("/api/admin/connexion", null, "motDePasse=faux" + i).statusCode());
        }
        HttpResponse<String> bloque = post("/api/admin/connexion", null, "motDePasse=admin-secret");
        assertEquals(429, bloque.statusCode(), bloque.body());
        assertTrue(bloque.body().contains("Trop de tentatives"), bloque.body());

        ServeurWeb sansAdmin = ServeurWeb.demarrer(0, marche, List.of(banque));
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + sansAdmin.port() + "/api/admin/comptes")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(503, r.statusCode(), r.body());
        } finally {
            sansAdmin.arreter();
        }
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
