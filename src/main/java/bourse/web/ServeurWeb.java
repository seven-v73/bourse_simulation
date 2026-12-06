package bourse.web;

import bourse.commun.AdministrationService;
import bourse.commun.BourseException;
import bourse.commun.Composante;
import bourse.commun.Composantes;
import bourse.commun.Consultation;
import bourse.commun.DateSimulee;
import bourse.commun.EngagementTerme;
import bourse.commun.EtatCompte;
import bourse.commun.InfluenceInfo;
import bourse.commun.InfoRobot;
import bourse.commun.MessageClient;
import bourse.commun.ParametresGestion;
import bourse.commun.ProfilGestion;
import bourse.commun.ResumeCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCompte;
import bourse.commun.ObservateurCours;
import bourse.commun.Evolution;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;
import bourse.commun.Sens;
import bourse.commun.SessionExpiree;
import bourse.commun.TypeOrdre;
import bourse.commun.PositionInfo;
import bourse.serveur.Banque;
import bourse.serveur.Marche;
import bourse.protocole.TraceRequete;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Interface web du serveur, pour tous les appareils du réseau (téléphones, tablettes,
 * ordinateurs sans Java). Sert les fichiers statiques de {@code bourse/web/}, une API
 * JSON qui s'appuie sur les mêmes banques et le même marché que les clients RMI, et
 * un flux en direct (Server-Sent Events) alimenté par les mêmes rappels.
 *
 * <p>Seul le JDK est utilisé ({@code com.sun.net.httpserver}).
 */
public final class ServeurWeb {

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8",
            "svg", "image/svg+xml",
            "png", "image/png",
            "webmanifest", "application/manifest+json",
            "json", "application/json; charset=utf-8");

    private final HttpServer http;
    /** Serveur HTTPS optionnel, sur les mêmes routes (null : HTTP seulement). */
    private volatile com.sun.net.httpserver.HttpsServer https;
    /** Mode « obligatoire » : toute requête HTTP est redirigée vers HTTPS. */
    private volatile boolean rediriger;
    private final java.util.concurrent.ExecutorService executeur;
    private final Marche marche;
    private final Map<String, Banque> banques = new LinkedHashMap<>();
    /** Adresses des appareils déjà vus : chaque nouvel appareil est signalé une fois dans le journal. */
    private final java.util.Set<String> appareils = ConcurrentHashMap.newKeySet();
    /** Jeton de session (celui de la banque) → banque qui l'a délivré. */
    private final Map<String, Banque> sessions = new ConcurrentHashMap<>();
    /** Administration (null : routes d'administration indisponibles). */
    private volatile AdministrationService administration;
    /** Essais de mots de passe administrateur, par adresse IP de l'appareil. */
    private final Freins freinsAdmin = new Freins();

    private ServeurWeb(int port, Marche marche, List<Banque> banques) throws IOException {
        this.marche = marche;
        for (Banque b : banques) {
            this.banques.put(b.getNom(), b);
        }
        http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::fichier);
        executeur = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "web");
            t.setDaemon(true);
            return t;
        });
        http.setExecutor(executeur);
    }

    /**
     * Ouvre aussi l'interface en HTTPS, sur les mêmes routes et les mêmes sessions.
     *
     * @param redirigerHttp vrai : les requêtes HTTP reçoivent une redirection vers HTTPS
     * @return le port HTTPS
     */
    public int activerHttps(int port, javax.net.ssl.SSLContext contexte, boolean redirigerHttp) throws IOException {
        com.sun.net.httpserver.HttpsServer s = com.sun.net.httpserver.HttpsServer.create(new InetSocketAddress(port), 0);
        s.setHttpsConfigurator(new com.sun.net.httpserver.HttpsConfigurator(contexte));
        s.createContext("/api/", this::api);
        s.createContext("/", this::fichier);
        s.setExecutor(executeur);
        s.start();
        https = s;
        rediriger = redirigerHttp;
        return s.getAddress().getPort();
    }

    /** Port HTTPS, ou 0 si HTTPS n'est pas actif. */
    public int portHttps() {
        com.sun.net.httpserver.HttpsServer s = https;
        return s == null ? 0 : s.getAddress().getPort();
    }

    /** En mode obligatoire, renvoie une requête HTTP vers son équivalent HTTPS. */
    private boolean redirige(HttpExchange ex) throws IOException {
        if (!rediriger || ex instanceof com.sun.net.httpserver.HttpsExchange) {
            return false;
        }
        try {
            String hote = ex.getRequestHeaders().getFirst("Host");
            hote = hote == null ? ex.getLocalAddress().getAddress().getHostAddress() : hote.replaceFirst(":\\d+$", "");
            if (!hote.matches("[A-Za-z0-9.\\-]+|\\[[0-9a-fA-F:]+\\]")) {
                hote = ex.getLocalAddress().getAddress().getHostAddress();
            }
            String cible = "https://" + hote + ":" + portHttps() + ex.getRequestURI().getRawPath()
                    + (ex.getRequestURI().getRawQuery() == null ? "" : "?" + ex.getRequestURI().getRawQuery());
            ex.getResponseHeaders().set("Location", cible);
            ex.sendResponseHeaders(308, -1);
        } finally {
            ex.close();
        }
        return true;
    }

    /** Démarre l'interface web sur toutes les interfaces, au port donné. */
    public static ServeurWeb demarrer(int port, Marche marche, List<Banque> banques) throws IOException {
        ServeurWeb s = new ServeurWeb(port, marche, banques);
        s.http.start();
        return s;
    }

    public int port() {
        return http.getAddress().getPort();
    }

    /**
     * Donne l'administration à l'interface web (routes {@code /api/admin/...}). Sans
     * cet appel, ces routes répondent 503. Les sessions administrateur sont celles de
     * l'administration, distinctes des sessions des clients.
     */
    public void utiliserAdministration(AdministrationService admin) {
        administration = admin;
    }

    public void arreter() {
        http.stop(0);
        if (https != null) {
            https.stop(0);
        }
    }

    // ------------------------------------------------------------------ fichiers statiques

    private void fichier(HttpExchange ex) throws IOException {
        if (redirige(ex)) {
            return;
        }
        signalerAppareil(ex);
        try {
            String chemin = ex.getRequestURI().getPath();
            if (chemin.equals("/")) {
                chemin = "/index.html";
            }
            if (chemin.contains("..") || !ex.getRequestMethod().equals("GET")) {
                envoyer(ex, 404, "text/plain; charset=utf-8", "Introuvable".getBytes(StandardCharsets.UTF_8));
                return;
            }
            try (InputStream in = ServeurWeb.class.getResourceAsStream("/bourse/web" + chemin)) {
                if (in == null) {
                    envoyer(ex, 404, "text/plain; charset=utf-8", "Introuvable".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                String extension = chemin.substring(chemin.lastIndexOf('.') + 1);
                ex.getResponseHeaders().set("Cache-Control", "no-cache");
                envoyer(ex, 200, TYPES.getOrDefault(extension, "application/octet-stream"), in.readAllBytes());
            }
        } finally {
            ex.close();
        }
    }

    // ------------------------------------------------------------------ API

    /** Erreur HTTP à renvoyer au navigateur, avec un message lisible. */
    private static final class ErreurHttp extends Exception {
        private static final long serialVersionUID = 1L;
        final int statut;

        ErreurHttp(int statut, String message) {
            super(message);
            this.statut = statut;
        }
    }

    /** Journalise la première visite de chaque appareil (utile pour vérifier l'accès réseau). */
    private void signalerAppareil(HttpExchange ex) {
        String ip = ex.getRemoteAddress().getAddress().getHostAddress();
        if (appareils.add(ip)) {
            System.out.printf("[Web] Nouvel appareil connecté : %s (%s)%n", ip,
                    decrireNavigateur(ex.getRequestHeaders().getFirst("User-Agent")));
        }
    }

    static String decrireNavigateur(String ua) {
        if (ua == null) {
            return "navigateur inconnu";
        }
        String systeme = ua.contains("Android") ? "Android" : ua.contains("iPhone") ? "iPhone"
                : ua.contains("iPad") ? "iPad" : ua.contains("Windows") ? "Windows"
                : ua.contains("Mac OS") ? "Mac" : ua.contains("Linux") ? "Linux" : "autre système";
        String navigateur = ua.contains("Edg/") ? "Edge" : ua.contains("Firefox/") ? "Firefox"
                : ua.contains("Chrome/") ? "Chrome" : ua.contains("Safari/") ? "Safari" : "navigateur";
        return systeme + ", " + navigateur;
    }

    private void api(HttpExchange ex) throws IOException {
        if (redirige(ex)) {
            return;
        }
        String route = ex.getRequestMethod() + " " + ex.getRequestURI().getPath().substring("/api".length());
        if (route.equals("GET /flux")) {
            flux(ex);
            return;
        }
        try {
            Object reponse;
            try {
                reponse = traiter(route, ex);
            } catch (ErreurHttp e) {
                json(ex, e.statut, Json.objet("erreur", e.getMessage()));
                return;
            } catch (BourseException e) {
                json(ex, 400, Json.objet("erreur", e.getMessage()));
                return;
            } catch (RuntimeException | RemoteException e) {
                System.err.println("[Web] Erreur sur " + route + " : " + e);
                json(ex, 500, Json.objet("erreur", "Erreur interne du serveur."));
                return;
            }
            json(ex, 200, reponse);
        } finally {
            ex.close();
        }
    }

    private Object traiter(String route, HttpExchange ex) throws ErreurHttp, BourseException, IOException {
        Map<String, String> p = route.startsWith("POST") ? formulaire(ex) : requete(ex);
        switch (route) {
            case "GET /info": {
                List<Object> liste = new ArrayList<>();
                for (Banque b : banques.values()) {
                    liste.add(Json.objet("nom", b.getNom(), "conditions", b.conditions(),
                            "taux", b.getTauxCourtage(), "minimum", b.getFraisMinimum(),
                            "decouvertMaximum", b.decouvertMaximum()));
                }
                return Json.objet("nom", "Cotalis", "banques", liste, "depotBienvenue", Banque.DEPOT_BIENVENUE,
                        "date", date(marche.calendrier()), "administration", administration != null);
            }
            case "GET /titres":
                return titres(marche.listerTitres());
            case "GET /historiques":
                return marche.historiques();
            case "GET /calendrier":
                return date(marche.calendrier());
            case "POST /connexion": {
                Banque b = banque(p.get("banque"));
                return session(b, b.connecterDepuis(p.get("identifiant"), p.get("motDePasse"), adresse(ex)));
            }
            case "POST /inscription": {
                Banque b = banque(p.get("banque"));
                return session(b, b.inscrireDepuis(p.get("identifiant"), p.get("nom"), p.get("motDePasse"), adresse(ex)));
            }
            default:
                break;
        }
        if (route.startsWith("GET /admin/") || route.startsWith("POST /admin/")) {
            return traiterAdmin(route, p, ex);
        }
        // Routes réservées aux clients connectés.
        String jeton = jeton(ex, p);
        Banque b = jeton == null ? null : sessions.get(jeton);
        if (b == null) {
            throw new ErreurHttp(401, "Session expirée : reconnectez-vous.");
        }
        try {
            return traiterConnecte(route, p, b, jeton);
        } catch (SessionExpiree e) {
            sessions.remove(jeton);
            throw new ErreurHttp(401, e.getMessage());
        }
    }

    private Object traiterConnecte(String route, Map<String, String> p, Banque b, String jeton)
            throws ErreurHttp, BourseException {
        switch (route) {
            case "POST /deconnexion":
                sessions.remove(jeton);
                b.deconnecter(jeton);
                return Json.objet("ok", true);
            case "GET /compte":
                return compte(b.consulterCompte(jeton));
            case "GET /historique": {
                List<Operation> ops = new ArrayList<>(b.historique(jeton));
                Collections.reverse(ops);
                return operations(ops);
            }
            case "POST /ordre": {
                long quantite = entier(p.get("quantite"));
                String pf = p.getOrDefault("portefeuille", "");
                String type = p.getOrDefault("type", "MARCHE").toUpperCase();
                if (type.equals("TERME")) {
                    Sens sens = "VENTE".equalsIgnoreCase(p.get("sens")) ? Sens.VENTE : Sens.ACHAT;
                    EngagementTerme e = b.ordreATerme(jeton, pf, p.get("code"), sens, quantite);
                    return Json.objet("aTerme", true, "engagement", engagement(e));
                }
                if (!type.equals("MARCHE")) {
                    TypeOrdre t;
                    try {
                        t = TypeOrdre.valueOf(type);
                    } catch (IllegalArgumentException ex) {
                        throw new ErreurHttp(400, "Type d'ordre inconnu : " + type);
                    }
                    Sens sens = "VENTE".equalsIgnoreCase(p.get("sens")) ? Sens.VENTE : Sens.ACHAT;
                    OrdreEnAttente o = b.placerOrdre(jeton, pf, p.get("code"), sens, quantite, t, montant(p.get("prix")));
                    return Json.objet("enAttente", true, "ordre", ordre(o));
                }
                ExecutionOrdre e = "VENTE".equalsIgnoreCase(p.get("sens"))
                        ? b.vendre(jeton, pf, p.get("code"), quantite)
                        : b.acheter(jeton, pf, p.get("code"), quantite);
                return Json.objet("code", e.code(), "sens", e.sens().name(), "quantite", e.quantite(),
                        "prix", e.prixUnitaire(), "frais", e.frais(), "montantNet", e.montantNet(),
                        "coursAvant", e.coursAvant(), "coursApres", e.coursApres(), "impact", e.impactPourcent());
            }
            case "POST /annuler":
                b.annulerOrdre(jeton, entier(p.get("id")));
                return compte(b.consulterCompte(jeton));
            case "GET /evolution": {
                Evolution ev = b.evolution(jeton);
                List<Object> instants = new ArrayList<>();
                for (long t : ev.instants()) {
                    instants.add(t);
                }
                return Json.objet("instants", instants, "valeurs", ev.valeurs());
            }
            case "POST /depot":
                b.deposer(jeton, montant(p.get("montant")));
                return compte(b.consulterCompte(jeton));
            case "POST /retrait":
                b.retirer(jeton, montant(p.get("montant")));
                return compte(b.consulterCompte(jeton));
            case "POST /portefeuille":
                b.creerPortefeuille(jeton, p.getOrDefault("nom", "").trim());
                return compte(b.consulterCompte(jeton));
            case "GET /consultation": {
                Consultation c = b.consulter(jeton);
                return Json.objet("compte", compte(c.etat()), "operations", operations(c.dernieresOperations()));
            }
            case "GET /banques":
                return Json.objet("banques", b.banques(), "banque", b.getNom());
            case "POST /virement":
                b.virer(jeton, texte(p.get("banque"), 40), texte(p.get("identifiant"), 64), montant(p.get("montant")),
                        texte(p.get("motif"), 80));
                return compte(b.consulterCompte(jeton));
            case "POST /cloture":
                b.cloturer(jeton, p.getOrDefault("motDePasse", ""));
                sessions.remove(jeton);
                return Json.objet("ok", true);
            case "GET /profil":
                return Json.objet("profil", profil(b.profil(jeton)), "decouvertMaximum", b.decouvertMaximum());
            case "POST /profil": {
                ProfilGestion actuel = b.profil(jeton);
                ProfilGestion nouveau = new ProfilGestion(
                        p.containsKey("decouvertAutorise") ? montant(p.get("decouvertAutorise")) : actuel.decouvertAutorise(),
                        p.containsKey("virementAutomatique") ? vrai(p.get("virementAutomatique")) : actuel.virementAutomatique(),
                        p.containsKey("seuilBas") ? montant(p.get("seuilBas")) : actuel.seuilBas(),
                        p.containsKey("montantCible") ? montant(p.get("montantCible")) : actuel.montantCible(),
                        p.containsKey("portefeuilleSource") ? texte(p.get("portefeuilleSource"), 64) : actuel.portefeuilleSource());
                b.definirProfil(jeton, nouveau);
                return compte(b.consulterCompte(jeton));
            }
            case "GET /messages": {
                List<Object> res = new ArrayList<>();
                for (MessageClient m : b.messages(jeton)) {
                    res.add(message(m));
                }
                return res;
            }
            case "POST /messages/lus":
                b.marquerMessagesLus(jeton);
                return Json.objet("ok", true, "messagesNonLus", 0);
            case "GET /composantes":
                return composantes(b.composantes(jeton));
            default:
                throw new ErreurHttp(404, "Route inconnue : " + route);
        }
    }

    // ------------------------------------------------------------------ administration

    /**
     * Routes d'administration. La session administrateur est celle de l'administration
     * (jeton distinct de ceux des clients, transmis de la même façon : en-tête
     * {@code Authorization: Bearer}) ; un jeton client y est refusé.
     */
    private Object traiterAdmin(String route, Map<String, String> p, HttpExchange ex)
            throws ErreurHttp, BourseException, RemoteException {
        AdministrationService a = administration;
        if (a == null) {
            throw new ErreurHttp(503, "Administration indisponible sur ce serveur.");
        }
        if (route.equals("POST /admin/connexion")) {
            String cle = adresse(ex);
            long reste = freinsAdmin.resteBlocage(cle);
            if (reste > 0) {
                throw new ErreurHttp(429, "Trop de tentatives : réessayez dans " + Freins.duree(reste) + ".");
            }
            String motDePasse = p.getOrDefault("motDePasse", "");
            if (motDePasse.isEmpty() || motDePasse.length() > 200) {
                freinsAdmin.echec(cle);
                throw new ErreurHttp(400, "Mot de passe administrateur incorrect.");
            }
            String jeton;
            try {
                jeton = a instanceof bourse.serveur.Administration adm
                        ? adm.connecterDepuis(motDePasse, "web " + cle) : a.connecter(motDePasse);
            } catch (BourseException e) {
                freinsAdmin.echec(cle);
                throw e;
            }
            freinsAdmin.succes(cle);
            System.out.println("[Web] Connexion administrateur depuis " + cle);
            return Json.objet("jeton", jeton, "date", date(a.calendrier()));
        }
        String jeton = jeton(ex, p);
        if (jeton == null || jeton.isEmpty()) {
            throw new ErreurHttp(401, "Session administrateur expirée : reconnectez-vous.");
        }
        try {
            switch (route) {
                case "POST /admin/deconnexion":
                    a.deconnecter(jeton);
                    return Json.objet("ok", true);
                case "GET /admin/comptes": {
                    List<Object> res = new ArrayList<>();
                    for (ResumeCompte r : a.comptes(jeton)) {
                        res.add(resume(r));
                    }
                    ParametresGestion g = a.parametres(jeton);
                    return Json.objet("comptes", res, "joursDecouvertMax", g.joursDecouvertMax(),
                            "date", date(a.calendrier()));
                }
                case "POST /admin/fermer-negatifs":
                    return Json.objet("fermes", a.fermerComptesNegatifs(jeton));
                case "POST /admin/fermer":
                    return Json.objet("message", a.fermerCompte(jeton, texte(p.get("banque"), 40),
                            texte(p.get("identifiant"), 64)));
                case "GET /admin/parametres":
                    return parametres(a.parametres(jeton));
                case "POST /admin/parametres": {
                    ParametresGestion actuel = a.parametres(jeton);
                    ParametresGestion nouveau = new ParametresGestion(
                            p.containsKey("joursDecouvertMax") ? jours(p.get("joursDecouvertMax")) : actuel.joursDecouvertMax(),
                            p.containsKey("joursInactivite") ? jours(p.get("joursInactivite")) : actuel.joursInactivite(),
                            p.containsKey("seuilInactivite") ? montant(p.get("seuilInactivite")) : actuel.seuilInactivite());
                    a.modifierParametres(jeton, nouveau);
                    return parametres(a.parametres(jeton));
                }
                case "GET /admin/robots": {
                    List<Object> res = new ArrayList<>();
                    for (InfoRobot r : a.robots(jeton)) {
                        res.add(Json.objet("nom", r.nom(), "strategie", r.strategie(), "description", r.description(),
                                "actif", r.actif(), "valeur", r.valeur(), "ordres", r.ordres(),
                                "dernierOrdre", r.dernierOrdre()));
                    }
                    return res;
                }
                case "POST /admin/robot":
                    a.activerRobot(jeton, texte(p.get("nom"), 80), vrai(p.get("actif")));
                    return Json.objet("ok", true);
                case "GET /admin/journal": {
                    List<Object> res = new ArrayList<>();
                    for (TraceRequete t : a.journal(jeton)) {
                        // Jamais le jeton de session : seulement les champs utiles de l'en-tête.
                        res.add(Json.objet("banque", t.banque(),
                                "type", t.entete() == null || t.entete().type() == null ? "" : t.entete().type().name(),
                                "numero", t.entete() == null ? 0 : t.entete().numero(),
                                "emetteur", t.entete() == null ? "" : t.entete().emetteur(),
                                "horodatage", t.entete() == null ? 0 : t.entete().horodatage(),
                                "statut", t.statut() == null ? "" : t.statut().name(),
                                "message", t.message(), "dureeMicros", t.dureeMicros()));
                    }
                    return res;
                }
                case "GET /admin/espace": {
                    List<Object> res = new ArrayList<>();
                    new java.util.TreeMap<>(a.espace(jeton)).forEach((type, n) -> res.add(Json.objet("type", type, "nombre", n)));
                    return res;
                }
                case "GET /admin/calendrier":
                    a.parametres(jeton); // vérifie la session
                    return date(a.calendrier());
                default:
                    throw new ErreurHttp(404, "Route inconnue : " + route);
            }
        } catch (SessionExpiree e) {
            throw new ErreurHttp(401, "Session administrateur expirée : reconnectez-vous.");
        }
    }

    private Banque banque(String nom) throws ErreurHttp {
        Banque b = nom == null ? null : banques.get(nom);
        if (b == null) {
            throw new ErreurHttp(400, "Choisissez une banque.");
        }
        return b;
    }

    private Object session(Banque b, String jeton) throws BourseException {
        if (sessions.size() > 200) {
            sessions.entrySet().removeIf(e -> !e.getValue().sessionActive(e.getKey())); // sessions expirées
        }
        sessions.put(jeton, b);
        EtatCompte etat = b.consulterCompte(jeton);
        return Json.objet("jeton", jeton, "banque", b.getNom(), "titulaire", etat.titulaire());
    }

    /** Adresse IP de l'appareil, pour freiner les essais de mots de passe venant d'une même machine. */
    private static String adresse(HttpExchange ex) {
        return ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private static String jeton(HttpExchange ex, Map<String, String> p) {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        return p.get("jeton");
    }

    private static long entier(String s) throws ErreurHttp {
        try {
            return Long.parseLong(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            throw new ErreurHttp(400, "Quantité invalide.");
        }
    }

    private static double montant(String s) throws ErreurHttp {
        try {
            return Double.parseDouble(s == null ? "" : s.trim().replace(',', '.').replace(" ", ""));
        } catch (NumberFormatException e) {
            throw new ErreurHttp(400, "Montant invalide.");
        }
    }

    private static int jours(String s) throws ErreurHttp {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            throw new ErreurHttp(400, "Nombre de jours invalide.");
        }
    }

    /** Case à cocher ou interrupteur d'un formulaire. */
    private static boolean vrai(String s) {
        return s != null && (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("oui") || s.equalsIgnoreCase("on")
                || s.equals("1"));
    }

    /** Texte saisi, nettoyé et borné (les contrôles complets restent ceux de la banque). */
    private static String texte(String s, int max) throws ErreurHttp {
        String t = s == null ? "" : s.trim();
        if (t.length() > max) {
            throw new ErreurHttp(400, "Texte trop long (" + max + " caractères au plus).");
        }
        return t;
    }

    // ------------------------------------------------------------------ flux en direct (SSE)

    /**
     * Flux d'événements : « cours » à chaque pas de cotation, et « compte » à chaque
     * revalorisation si un jeton valide est fourni. Les observateurs sont les mêmes
     * que ceux des clients RMI, appelés localement. Quand le navigateur se déconnecte,
     * ils lèvent une exception et le marché ou la banque les retire.
     */
    private void flux(HttpExchange ex) throws IOException {
        String jeton = requete(ex).get("jeton");
        Banque banque = jeton == null ? null : sessions.get(jeton);
        BlockingQueue<String> file = new LinkedBlockingQueue<>(64);
        AtomicBoolean ferme = new AtomicBoolean();
        ObservateurCours cours = titres -> {
            if (ferme.get()) {
                throw new RemoteException("flux fermé");
            }
            pousser(file, evenement("cours", titres(titres)));
        };
        ObservateurCompte compte = new ObservateurCompte() {
            @Override
            public void compteMisAJour(EtatCompte etat) throws RemoteException {
                if (ferme.get()) {
                    throw new RemoteException("flux fermé");
                }
                pousser(file, evenement("compte", compte(etat)));
            }

            @Override
            public void messageRecu(MessageClient m) throws RemoteException {
                if (ferme.get()) {
                    throw new RemoteException("flux fermé");
                }
                pousser(file, evenement("message", message(m)));
            }
        };
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.getResponseHeaders().set("X-Accel-Buffering", "no");
        ex.sendResponseHeaders(200, 0);
        try (OutputStream out = ex.getResponseBody()) {
            marche.abonner(cours);
            StringBuilder initial = new StringBuilder("retry: 3000\n\n");
            initial.append(evenement("cours", titres(marche.listerTitres())));
            if (banque != null) {
                banque.abonner(jeton, compte);
                initial.append(evenement("compte", compte(banque.consulterCompte(jeton))));
            }
            out.write(initial.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (true) {
                String m = file.poll(20, TimeUnit.SECONDS);
                out.write((m == null ? ": ping\n\n" : m).getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (IOException | BourseException e) {
            // navigateur parti ou session expirée : fin du flux
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            ferme.set(true);
            marche.desabonner(cours);
            if (banque != null) {
                banque.desabonner(jeton, compte);
            }
            ex.close();
        }
    }

    private static void pousser(BlockingQueue<String> file, String evenement) {
        if (!file.offer(evenement)) {
            file.clear(); // navigateur trop lent : on repart du dernier état
            file.offer(evenement);
        }
    }

    private static String evenement(String type, Object donnees) {
        return "event: " + type + "\ndata: " + Json.ecrire(donnees) + "\n\n";
    }

    // ------------------------------------------------------------------ conversions JSON

    private static List<Object> titres(List<InfoTitre> titres) {
        List<Object> res = new ArrayList<>();
        for (InfoTitre t : titres) {
            res.add(Json.objet("code", t.code(), "libelle", t.libelle(), "type", t.type().libelle(),
                    "cours", t.cours(), "ouverture", t.coursOuverture(), "variation", t.variation(),
                    "details", t.details()));
        }
        return res;
    }

    private static Object compte(EtatCompte e) {
        List<Object> pfs = new ArrayList<>();
        double plusValue = 0;
        for (EtatPortefeuille pf : e.portefeuilles()) {
            List<Object> lignes = new ArrayList<>();
            for (PositionInfo l : pf.positions()) {
                lignes.add(Json.objet("code", l.code(), "libelle", l.libelle(), "type", l.type().libelle(),
                        "quantite", l.quantite(), "prixRevient", l.prixRevient(), "cours", l.coursActuel(),
                        "valeur", l.valeur(), "plusValue", l.plusValue(), "plusValuePourcent", l.plusValuePourcent()));
            }
            plusValue += pf.plusValue();
            pfs.add(Json.objet("nom", pf.nom(), "valeur", pf.valeur(), "positions", lignes));
        }
        List<Object> ordres = new ArrayList<>();
        for (OrdreEnAttente o : e.ordres()) {
            ordres.add(ordre(o));
        }
        List<Object> engagements = new ArrayList<>();
        if (e.engagements() != null) {
            for (EngagementTerme t : e.engagements()) {
                engagements.add(engagement(t));
            }
        }
        Map<String, Object> res = Json.objet("titulaire", e.titulaire(), "etablissement", e.etablissement(),
                "liquidites", e.liquidites(), "valeurTitres", e.valeurTitres(), "valeurTotale", e.valeurTotale(),
                "plusValue", plusValue, "portefeuilles", pfs, "ordres", ordres);
        res.put("decouvertAutorise", e.decouvertAutorise());
        res.put("disponible", e.engagements() == null ? e.liquidites() + e.decouvertAutorise() : e.disponible());
        res.put("engagements", engagements);
        res.put("soldeEngagements", e.engagements() == null ? 0.0 : e.soldeEngagements());
        res.put("profil", e.profil() == null ? null : profil(e.profil()));
        res.put("messagesNonLus", e.messagesNonLus());
        res.put("joursDebiteur", e.joursDebiteur());
        res.put("date", e.date() == null ? null : date(e.date()));
        return res;
    }

    private static Object engagement(EngagementTerme t) {
        return Json.objet("id", t.id(), "sens", t.sens().name(), "code", t.code(), "quantite", t.quantite(),
                "prix", t.prix(), "frais", t.frais(), "montant", t.montant(), "portefeuille", t.portefeuille(),
                "dateSimulee", t.dateSimulee(), "echeance", t.echeance(), "echeanceLibelle", t.echeanceLibelle(),
                "description", t.description());
    }

    private static Object profil(ProfilGestion g) {
        return Json.objet("decouvertAutorise", g.decouvertAutorise(), "virementAutomatique", g.virementAutomatique(),
                "seuilBas", g.seuilBas(), "montantCible", g.montantCible(), "portefeuilleSource", g.portefeuilleSource());
    }

    private static Object date(DateSimulee d) {
        if (d == null) {
            return null;
        }
        return Json.objet("pas", d.pas(), "date", d.date().toString(), "libelle", d.libelle(), "mois", d.mois(),
                "finDeMois", d.finDeMois());
    }

    private static Object message(MessageClient m) {
        return Json.objet("id", m.id(), "nature", m.nature().name(), "libelle", m.nature().libelle(),
                "titre", m.titre(), "texte", m.texte(), "date", m.dateSimulee(),
                "horodatage", m.date() == null ? null : m.date().toString(), "lu", m.lu());
    }

    private static List<Object> operations(List<Operation> ops) {
        List<Object> res = new ArrayList<>();
        for (Operation o : ops) {
            res.add(Json.objet("date", o.date().toString(), "libelle", o.libelle(), "montant", o.montant()));
        }
        return res;
    }

    private static Object composantes(Composantes c) {
        List<Object> lignes = new ArrayList<>();
        for (Composante l : c.lignes()) {
            lignes.add(Json.objet("portefeuille", l.portefeuille(), "code", l.code(), "libelle", l.libelle(),
                    "type", l.type().libelle(), "quantite", l.quantite(), "cours", l.cours()));
        }
        List<Object> influences = new ArrayList<>();
        for (InfluenceInfo i : c.influences()) {
            influences.add(Json.objet("pas", i.pas(), "date", i.date(), "porteur", i.porteur(), "code", i.code(),
                    "sens", i.sens().name(), "quantite", i.quantite(), "coursAvant", i.coursAvant(),
                    "coursApres", i.coursApres(), "variation", i.variationPourcent()));
        }
        return Json.objet("pasFin", c.pasFin(), "lignes", lignes, "influences", influences);
    }

    private static Object resume(ResumeCompte r) {
        return Json.objet("banque", r.banque(), "identifiant", r.identifiant(), "titulaire", r.titulaire(),
                "liquidites", r.liquidites(), "valeurTotale", r.valeurTotale(), "decouvertAutorise", r.decouvertAutorise(),
                "positions", r.positions(), "engagements", r.engagements(), "joursDebiteur", r.joursDebiteur(),
                "joursInactivite", r.joursInactivite(), "fermable", r.fermable(), "clos", r.clos(),
                "cloture", r.cloture());
    }

    private static Object parametres(ParametresGestion g) {
        return Json.objet("joursDecouvertMax", g.joursDecouvertMax(), "joursInactivite", g.joursInactivite(),
                "seuilInactivite", g.seuilInactivite());
    }

    private static Object ordre(OrdreEnAttente o) {
        return Json.objet("id", o.id(), "type", o.type().name(), "sens", o.sens().name(), "code", o.code(),
                "quantite", o.quantite(), "prix", o.prix(), "portefeuille", o.portefeuille(),
                "description", o.description(), "creeLe", o.creeLe().toString());
    }

    // ------------------------------------------------------------------ HTTP

    private static Map<String, String> requete(HttpExchange ex) {
        return decoder(ex.getRequestURI().getRawQuery());
    }

    private static Map<String, String> formulaire(HttpExchange ex) throws IOException {
        byte[] corps = ex.getRequestBody().readNBytes(16_384);
        Map<String, String> p = decoder(ex.getRequestURI().getRawQuery());
        p.putAll(decoder(new String(corps, StandardCharsets.UTF_8)));
        return p;
    }

    private static Map<String, String> decoder(String brut) {
        Map<String, String> p = new HashMap<>();
        if (brut == null || brut.isEmpty()) {
            return p;
        }
        for (String paire : brut.split("&")) {
            int i = paire.indexOf('=');
            String cle = i < 0 ? paire : paire.substring(0, i);
            String val = i < 0 ? "" : paire.substring(i + 1);
            p.put(URLDecoder.decode(cle, StandardCharsets.UTF_8), URLDecoder.decode(val, StandardCharsets.UTF_8));
        }
        return p;
    }

    private static void json(HttpExchange ex, int statut, Object valeur) throws IOException {
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        envoyer(ex, statut, "application/json; charset=utf-8", Json.ecrire(valeur).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Politique de sécurité du contenu : seuls les scripts, styles et images servis par
     * Cotalis sont autorisés (aucun script en ligne ni externe), et la page ne peut pas
     * être affichée dans un cadre d'un autre site.
     */
    static final String POLITIQUE = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

    private static void envoyer(HttpExchange ex, int statut, String type, byte[] corps) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("Content-Security-Policy", POLITIQUE);
        ex.getResponseHeaders().set("X-Frame-Options", "DENY");
        ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        ex.sendResponseHeaders(statut, corps.length == 0 ? -1 : corps.length);
        if (corps.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(corps);
            }
        }
    }
}
