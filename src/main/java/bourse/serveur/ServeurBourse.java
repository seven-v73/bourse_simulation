package bourse.serveur;

import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.Sens;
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
        Marche marche = new Marche(periode, 60, port);
        creerTitres(marche);
        Banque alpha = new Banque("BanqueAlpha", marche, 0.0020, 1.50, port);
        Banque nord = new Banque("CreditNord", marche, 0.0035, 1.00, port);

        Persistance base = ouvrirBase(marche, alpha, nord);

        registre.rebind(BourseService.NOM_REGISTRE, marche);
        registre.rebind(BanqueService.PREFIXE_REGISTRE + alpha.getNom(), alpha);
        registre.rebind(BanqueService.PREFIXE_REGISTRE + nord.getNom(), nord);
        marche.demarrer();

        ServeurWeb web = null;
        try {
            web = ServeurWeb.demarrer(portWeb, marche, List.of(alpha, nord));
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
            marche.arreter();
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
    private static Persistance ouvrirBase(Marche marche, Banque alpha, Banque nord) throws BourseException {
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

    private static void creerTitres(Marche m) {
        // Sociétés et émetteurs fictifs.
        m.ajouterTitre(new Action("NEXA", "Nexa Technologies", 132.40, 0.006, 150_000));
        m.ajouterTitre(new Action("BORE", "Énergies Boréales", 41.80, 0.005, 400_000));
        m.ajouterTitre(new Action("DELT", "Delta Aéronautique", 86.10, 0.007, 120_000));
        m.ajouterTitre(new Action("AGRO", "Agro Vallée", 27.35, 0.004, 300_000));
        m.ajouterTitre(new Action("LUME", "Laboratoires Lumen", 64.90, 0.008, 100_000));
        m.ajouterTitre(new Action("ORIO", "Moteurs Orion", 18.20, 0.010, 250_000));

        m.ajouterTitre(new Obligation("ET10", "Emprunt d'État 10 ans 2,75 %", 1000, 0.0275, 10, 0.030, 40_000));
        m.ajouterTitre(new Obligation("ET30", "Emprunt d'État 30 ans 3,25 %", 1000, 0.0325, 30, 0.034, 25_000));
        m.ajouterTitre(new Obligation("NEX5", "Nexa Technologies 5 ans 4 %", 1000, 0.0400, 5, 0.042, 10_000));
        m.ajouterTitre(new Obligation("ORI7", "Moteurs Orion 7 ans 6,5 %", 1000, 0.0650, 7, 0.070, 6_000));
    }

    private static void creerClients(Banque alpha, Banque nord) throws BourseException {
        Client alice = alpha.ouvrirCompte("alice", "Alice Martin", "alice", 50_000);
        alpha.ordre(alice, null, "NEXA", Sens.ACHAT, 100);
        alpha.ordre(alice, null, "BORE", Sens.ACHAT, 200);
        alpha.ordre(alice, null, "ET10", Sens.ACHAT, 10);

        Client bob = alpha.ouvrirCompte("bob", "Bob Durand", "bob", 20_000);
        synchronized (bob) {
            bob.creerPortefeuille("PEA");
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
