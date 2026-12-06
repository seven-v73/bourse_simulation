package bourse.serveur;

import bourse.commun.AdministrationService;
import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.Sens;
import bourse.espace.EspaceService;
import bourse.espace.EspaceTuples;
import bourse.porteur.ActiviteGrosPorteur;
import bourse.porteur.strategie.Strategies;
import bourse.reseau.Decouverte;
import bourse.reseau.Reseau;
import bourse.web.ServeurWeb;

import java.nio.file.Path;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;

/**
 * Point d'entrée du serveur : registre RMI, marché, banques, base de données,
 * interface web et découverte sur le réseau local.
 *
 * <pre>java bourse.serveur.ServeurBourse [port] [hôte|auto] [période_ms] [port_web]</pre>
 */
public class ServeurBourse {

    /** Adresse de l'interface web du dernier serveur démarré dans cette JVM (null : désactivée). */
    private static volatile String adresseWeb;

    public static String adresseWeb() {
        return adresseWeb;
    }

    /**
     * Dossier de la base H2 et du certificat HTTPS :
     * <ol>
     *   <li>{@code -Dcotalis.donnees=...} s'il est indiqué ;</li>
     *   <li>application empaquetée (jpackage) : dossier de données de l'utilisateur, car
     *       le dossier d'installation peut être en lecture seule
     *       ({@code %LOCALAPPDATA%\Cotalis}, {@code ~/.local/share/cotalis}...) ;</li>
     *   <li>sinon {@code donnees/} à côté de {@code bourse.jar}, quel que soit le dossier
     *       depuis lequel Java a été lancé (double-clic, raccourci, autre terminal).</li>
     * </ol>
     */
    public static Path dossierDonnees() {
        return dossierDonnees(System.getProperty("cotalis.donnees"), System.getProperty("jpackage.app-path"),
                emplacementJar(), System.getenv(), System.getProperty("os.name", ""), System.getProperty("user.home", "."));
    }

    static Path dossierDonnees(String propriete, String applicationEmpaquetee, Path jar,
                               java.util.Map<String, String> env, String systeme, String accueil) {
        if (propriete != null && !propriete.isBlank()) {
            return Path.of(propriete);
        }
        if (applicationEmpaquetee != null && !applicationEmpaquetee.isBlank()) {
            String os = systeme.toLowerCase(java.util.Locale.ROOT);
            if (os.startsWith("win")) {
                String local = env.get("LOCALAPPDATA");
                return (local != null && !local.isBlank() ? Path.of(local) : Path.of(accueil, "AppData", "Local")).resolve("Cotalis");
            }
            if (os.contains("mac")) {
                return Path.of(accueil, "Library", "Application Support", "Cotalis");
            }
            String xdg = env.get("XDG_DATA_HOME");
            return (xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(accueil, ".local", "share")).resolve("cotalis");
        }
        if (jar != null && jar.getParent() != null) {
            return jar.getParent().resolve("donnees");
        }
        return Path.of("donnees");
    }

    /** Fichier bourse.jar en cours d'exécution (null : lancé depuis des classes, en développement). */
    private static Path emplacementJar() {
        try {
            Path p = Path.of(ServeurBourse.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return java.nio.file.Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar") ? p : null;
        } catch (Exception | Error e) {
            return null;
        }
    }

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : Reseau.PORT_RMI;
        String hote = args.length > 1 ? args[1] : "auto";
        long periode = args.length > 2 ? Long.parseLong(args[2]) : 2000;
        int portWeb = args.length > 3 ? Integer.parseInt(args[3]) : Reseau.PORT_WEB;

        demarrer(port, hote, periode, portWeb);
        System.out.println("Ctrl+C pour arrêter.");
        Thread.currentThread().join();
    }

    /** Démarre le serveur avec l'interface web sur le port par défaut. */
    public static Marche demarrer(int port, String hote, long periode) throws Exception {
        return demarrer(port, hote, periode, Reseau.PORT_WEB);
    }

    /**
     * Démarre le serveur dans la JVM courante (utilisé aussi par le lanceur graphique).
     *
     * @param hote adresse annoncée aux postes ; {@code auto} (ou vide) : adresse sur le réseau local
     * @return le marché
     */
    public static Marche demarrer(int port, String hote, long periode, int portWeb) throws Exception {
        if (hote == null || hote.isBlank() || hote.equalsIgnoreCase("auto")) {
            hote = Reseau.adresseLocale();
        }
        // Adresse inscrite dans les souches RMI, et délai maximal d'un rappel vers un poste.
        System.setProperty("java.rmi.server.hostname", hote);
        Reseau.filtrerDeserialisation();
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", "5000");

        // Le registre d'abord : si le port est pris, on échoue avant d'ouvrir la base.
        Registry registre = LocateRegistry.createRegistry(port);

        // Une « année » = 60 pas : les coupons tombent toutes les 2 minutes avec la période par défaut.
        // Tous les objets partagent le port du registre : une seule règle de pare-feu côté serveur.
        // Un pas de cotation = un jour de bourse ; les coupons tombent une fois par an (252 jours).
        // Tous les objets partagent le port du registre : une seule règle de pare-feu côté serveur.
        Marche marche = new Marche(periode, Calendrier.JOURS_PAR_AN, port);
        creerTitres(marche);
        EspaceTuples espace = new EspaceTuples(port);
        marche.utiliserEspace(espace);
        Banque alpha = new Banque("BanqueAlpha", marche, 0.0020, 1.50, port);
        Banque nord = new Banque("CreditNord", marche, 0.0035, 1.00, port);
        alpha.accorderDecouvertMaximum(5_000);
        nord.accorderDecouvertMaximum(2_000);
        List<Banque> banques = List.of(alpha, nord);
        Banque.relier(banques);
        Reglages reglages = new Reglages();
        for (Banque b : banques) {
            b.utiliser(reglages);
        }

        Persistance base = ouvrirBase(marche, alpha, nord, reglages);

        // Gros porteurs automatiques : une activité par gros porteur, ordres passés par l'espace.
        List<ActiviteGrosPorteur> robots = new java.util.ArrayList<>();
        if (!"non".equalsIgnoreCase(System.getProperty("cotalis.robots", "oui"))) {
            long rythme = Math.max(1_500, periode);
            Object[][] definitions = {
                    {"Fonds Titan", "Accumulation / distribution", 30_000_000.0},
                    {"Momentum Capital", "Suiveur de tendance", 15_000_000.0},
                    {"Arbitrage Sud", "Contrarien", 10_000_000.0}};
            for (Object[] d : definitions) {
                String nomRobot = (String) d[0];
                double capital = (Double) d[2];
                robots.add(new ActiviteGrosPorteur(nomRobot, Strategies.creer((String) d[1]), espace, marche,
                        () -> marche.ouvrirSessionRobot(nomRobot, capital), rythme));
            }
        }
        String motDePasseAdmin = System.getProperty("cotalis.admin.motDePasse");
        if (motDePasseAdmin == null || motDePasseAdmin.isBlank()) {
            motDePasseAdmin = Administration.motDePasseAleatoire();
        }
        ServeurBourse.motDePasseAdmin = motDePasseAdmin;
        Administration admin = new Administration(banques, marche, reglages, robots, motDePasseAdmin, port);

        registre.rebind(BourseService.NOM_REGISTRE, marche);
        registre.rebind(BanqueService.PREFIXE_REGISTRE + alpha.getNom(), alpha);
        registre.rebind(BanqueService.PREFIXE_REGISTRE + nord.getNom(), nord);
        registre.rebind(AdministrationService.NOM_REGISTRE, admin);
        if ("oui".equalsIgnoreCase(System.getProperty("cotalis.espace.distant", "non"))) {
            // Participants répartis sur d'autres machines : à réserver à un réseau de confiance.
            registre.rebind(EspaceService.NOM_REGISTRE, espace);
            System.out.println("[Espace] Espace de tuples publié dans le registre RMI (« Espace »).");
        }
        marche.demarrer();
        for (Banque b : banques) {
            b.demarrerGestionnaire(espace);
        }
        for (ActiviteGrosPorteur r : robots) {
            r.demarrer(true);
        }

        ServeurWeb web = null;
        try {
            web = ServeurWeb.demarrer(portWeb, marche, List.of(alpha, nord));
            web.utiliserAdministration(admin);
            adresseWeb = "http://" + hote + ":" + web.port();
        } catch (java.io.IOException e) {
            System.out.printf("[Web] Port %d indisponible : interface web désactivée (%s)%n", portWeb, e.getMessage());
        }
        if (web != null) {
            activerHttps(web, hote, portWeb);
        }
        boolean annonce = Decouverte.repondre(hote, port, web == null ? 0 : web.port());

        ServeurWeb webFinal = web;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            robots.forEach(ActiviteGrosPorteur::arreter);
            banques.forEach(Banque::arreter);
            marche.arreter();
            espace.arreter();
            if (webFinal != null) {
                webFinal.arreter();
            }
            if (base != null) {
                base.close();
            }
        }, "arret-serveur"));

        System.out.printf("Serveur Cotalis prêt sur %s:%d (cotation toutes les %d ms)%n", hote, port, periode);
        System.out.println("Services : " + String.join(", ", registre.list()));
        if (web != null) {
            System.out.printf("Interface web : http://%s:%d  (téléphones, tablettes, navigateurs)%n", hote, web.port());
        }
        System.out.println(annonce
                ? "Découverte automatique active : les postes du réseau trouvent ce serveur sans saisir d'adresse."
                : "Découverte automatique indisponible (port " + Reseau.PORT_DECOUVERTE + " déjà pris).");
        System.out.println("Comptes de démonstration : alice/alice et bob/bob (BanqueAlpha), claire/claire (CreditNord)");
        System.out.println("Activités : horloge, " + marche.titres().size() + " gestionnaires de valeur, "
                + banques.size() + " gestionnaires de banque" + (robots.isEmpty() ? "" : ", gros porteurs "
                + ActiviteGrosPorteur.resume(robots)) + " — coordonnés par l'espace de tuples.");
        System.out.println("Administration : mot de passe « " + motDePasseAdmin + " »"
                + (System.getProperty("cotalis.admin.motDePasse") == null ? " (tiré au hasard ; -Dcotalis.admin.motDePasse=... pour le fixer)" : ""));
        System.out.println("Jour de bourse simulé : " + marche.calendrier().libelle());
        return marche;
    }

    /**
     * HTTPS selon {@code -Dcotalis.web.https} : {@code non}, {@code oui} (par défaut : HTTP
     * et HTTPS côte à côte) ou {@code obligatoire} (HTTP redirige vers HTTPS). Port :
     * {@code -Dcotalis.web.portHttps} (par défaut 8443, ou port web + 363).
     */
    private static void activerHttps(ServeurWeb web, String hote, int portWeb) {
        String mode = System.getProperty("cotalis.web.https", "oui").trim().toLowerCase();
        if (mode.equals("non")) {
            return;
        }
        int port = Integer.getInteger("cotalis.web.portHttps", portWeb == 0 ? 0 : portWeb + 363);
        try {
            bourse.web.Certificat c = bourse.web.Certificat.preparer(dossierDonnees(), hote);
            int p = web.activerHttps(port, c.contexte(), mode.equals("obligatoire"));
            adresseWebSecurisee = "https://" + hote + ":" + p;
            if (mode.equals("obligatoire")) {
                adresseWeb = adresseWebSecurisee;
            }
            System.out.printf("[Web] HTTPS actif : %s%s%n", adresseWebSecurisee,
                    mode.equals("obligatoire") ? " (HTTP redirigé)" : "");
            System.out.printf("[Web] Certificat auto-signé%s, empreinte SHA-256 :%n      %s%n",
                    c.nouveau() ? " créé" : "", c.empreinte());
        } catch (Exception e) {
            System.out.println("[Web] HTTPS indisponible, interface en HTTP seulement : " + e.getMessage());
        }
    }

    private static volatile String adresseWebSecurisee;

    /** Adresse HTTPS de l'interface web (null : HTTPS inactif). */
    public static String adresseWebSecurisee() {
        return adresseWebSecurisee;
    }

    /**
     * Ouvre la base, recharge l'état enregistré (ou crée les données de démonstration
     * au premier démarrage), puis branche l'enregistrement continu. En cas d'échec,
     * le serveur fonctionne en mémoire.
     */
    private static Persistance ouvrirBase(Marche marche, Banque alpha, Banque nord, Reglages reglages)
            throws BourseException {
        Persistance base;
        try {
            base = Persistance.fichier(dossierDonnees());
        } catch (java.sql.SQLException e) {
            System.out.println("[Base] Indisponible, données en mémoire seulement : " + e.getMessage());
            creerClients(alpha, nord);
            return null;
        }
        try {
            boolean premierDemarrage = base.estVide();
            int titres = base.restaurerMarche(marche);
            int clients = base.restaurerBanque(alpha) + base.restaurerBanque(nord);
            int porteurs = base.restaurerGrosPorteurs(marche);
            base.restaurerInfluences(marche);
            base.restaurerParametres(reglages);
            marche.utiliser(base);
            alpha.utiliser(base);
            nord.utiliser(base);
            if (premierDemarrage) {
                creerClients(alpha, nord);
                System.out.println("[Base] Nouvelle base créée : " + base.description());
            } else {
                System.out.printf("[Base] %d clients, %d gros porteurs et %d titres rechargés depuis %s%n",
                        clients, porteurs, titres, base.description());
            }
        } catch (java.sql.SQLException e) {
            System.out.println("[Base] Lecture impossible : " + e.getMessage());
        }
        return base;
    }

    /** Titres du catalogue (celui du dossier des données s'il existe, sinon celui de l'application). */
    private static void creerTitres(Marche m) throws java.io.IOException {
        List<Titre> titres;
        try {
            titres = Catalogue.charger(dossierDonnees());
        } catch (java.io.IOException | RuntimeException e) {
            System.out.println("[Marché] Catalogue local illisible (" + e.getMessage() + ") : catalogue de l'application.");
            titres = Catalogue.charger(null);
        }
        for (Titre t : titres) {
            m.ajouterTitre(t);
        }
    }

    /** Mot de passe de l'administration du dernier serveur démarré dans cette JVM. */
    private static volatile String motDePasseAdmin;

    public static String motDePasseAdmin() {
        return motDePasseAdmin;
    }

    private static void creerClients(Banque alpha, Banque nord) throws BourseException {
        Client alice = alpha.ouvrirCompte("alice", "Alice Martin", "alice", 50_000);
        alpha.ordre(alice, null, "NEXA", Sens.ACHAT, 100);
        alpha.ordre(alice, null, "BORE", Sens.ACHAT, 200);
        alpha.ordre(alice, null, "ET10", Sens.ACHAT, 10);

        Client bob = alpha.ouvrirCompte("bob", "Bob Durand", "bob", 20_000);
        synchronized (bob) {
            bob.creerPortefeuille("PEA");
            // Gestion différenciée de démonstration : découvert de 2 000 €, et vente automatique de
            // titres du PEA si les liquidités passent sous 2 000 € (pour remonter à 5 000 €).
            bob.definirProfil(2_000_00, true, 2_000_00, 5_000_00, "PEA");
            bob.enregistrer();
        }
        alpha.ordre(bob, "PEA", "DELT", Sens.ACHAT, 80);
        alpha.ordre(bob, null, "ORI7", Sens.ACHAT, 5);

        Client claire = nord.ouvrirCompte("claire", "Claire Petit", "claire", 100_000);
        nord.ordre(claire, null, "LUME", Sens.ACHAT, 300);
        nord.ordre(claire, null, "AGRO", Sens.ACHAT, 500);
        nord.ordre(claire, null, "ET30", Sens.ACHAT, 20);
    }
}
