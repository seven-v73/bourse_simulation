package bourse.porteur;

import bourse.reseau.Reseau;
import bourse.client.Affichage;
import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.EtatCompte;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.PositionInfo;
import bourse.commun.Sens;
import bourse.commun.TypeTitre;
import bourse.porteur.strategie.Contexte;
import bourse.porteur.strategie.Decision;
import bourse.porteur.strategie.Strategie;
import bourse.porteur.strategie.Strategies;

import java.rmi.RemoteException;
import java.util.List;
import java.util.Random;
import java.util.Scanner;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Gros porteur (fonds, institutionnel) : accède directement au marché à distance et
 * passe des ordres massifs qui font bouger les cours, ce qui se répercute sur la
 * valorisation des portefeuilles de tous les clients des banques.
 *
 * <pre>java bourse.porteur.GrosPorteur [nom] [capital] [auto|manuel|nom de stratégie] [hôte] [port]</pre>
 *
 * <p>Le mot de passe du compte est demandé au lancement (ou lu dans la variable
 * d'environnement {@code COTALIS_MOT_DE_PASSE}, pour les scripts).</p>
 *
 * <p>En mode {@code auto}, il enchaîne des cycles : accumulation progressive d'un titre
 * (le cours monte), conservation, puis distribution (le cours redescend).
 */
public class GrosPorteur {

    private final BourseService bourse;
    private final String jeton;
    private final String nom;
    private final Random alea = new Random();

    /**
     * Ouvre le compte (ou le rouvre : le mot de passe doit alors correspondre et le
     * capital est ignoré).
     */
    public GrosPorteur(BourseService bourse, String nom, String motDePasse, double capital)
            throws RemoteException, BourseException {
        this.bourse = bourse;
        this.nom = nom.trim();
        this.jeton = bourse.connecterGrosPorteur(nom, motDePasse, capital);
    }

    public static void main(String[] args) throws Exception {
        String nom = args.length > 0 ? args[0] : "Fonds Titan";
        double capital = args.length > 1 ? Double.parseDouble(args[1]) : 20_000_000;
        String mode = args.length > 2 ? args[2] : "auto";
        String hote = args.length > 3 ? args[3] : "localhost";
        int port = args.length > 4 ? Integer.parseInt(args[4]) : 1099;

        BourseService bourse = (BourseService) Reseau.registre(hote, port).lookup(BourseService.NOM_REGISTRE);
        String motDePasse = System.getenv("COTALIS_MOT_DE_PASSE");
        if (motDePasse == null) {
            java.io.Console console = System.console();
            if (console == null) {
                System.err.println("Mot de passe requis : lancez dans un terminal, ou définissez COTALIS_MOT_DE_PASSE.");
                return;
            }
            motDePasse = new String(console.readPassword("Mot de passe du compte « %s » : ", nom));
        }
        GrosPorteur porteur = new GrosPorteur(bourse, nom, motDePasse, capital);
        System.out.printf("Gros porteur « %s » connecté au marché (%s).%n", nom, mode);
        if (mode.equalsIgnoreCase("manuel")) {
            porteur.modeManuel();
        } else if (mode.equalsIgnoreCase("auto")) {
            porteur.modeAutomatique();
        } else {
            // Nom d'une stratégie du registre : « Suiveur de tendance », « Contrarien »...
            porteur.executerStrategie(Strategies.creer(mode), System.out::println, () -> true);
        }
    }

    // ------------------------------------------------------------------ stratégie automatique

    public String getNom() {
        return nom;
    }

    /** Accès direct au marché, pour l'interface graphique. */
    public BourseService bourse() {
        return bourse;
    }

    public String jeton() {
        return jeton;
    }

    private void modeAutomatique() throws InterruptedException {
        executerStrategie(System.out::println, () -> true);
    }

    /**
     * Enchaîne les cycles accumulation / conservation / distribution tant que
     * {@code continuer} renvoie vrai.
     *
     * @param journal reçoit le compte-rendu de chaque étape
     */
    public void executerStrategie(Consumer<String> journal, BooleanSupplier continuer) throws InterruptedException {
        while (continuer.getAsBoolean()) {
            try {
                cycle(journal, continuer);
            } catch (BourseException e) {
                journal.accept("Ordre refusé : " + e.getMessage());
                pause(3000, continuer);
            } catch (RemoteException e) {
                journal.accept("Marché injoignable : " + e.getMessage());
                pause(5000, continuer);
            }
        }
        journal.accept(">>> Stratégie automatique arrêtée.");
    }

    /**
     * Applique une stratégie du registre ({@link Strategies}) à chaque tour, tant que
     * {@code continuer} renvoie vrai : la stratégie voit les cours, leur historique et le
     * compte, et rend des décisions d'achat ou de vente exécutées aussitôt sur le marché.
     */
    public void executerStrategie(Strategie strategie, Consumer<String> journal, BooleanSupplier continuer)
            throws InterruptedException {
        journal.accept(">>> Stratégie « " + strategie.nom() + " » : " + strategie.description());
        while (continuer.getAsBoolean()) {
            try {
                Contexte ctx = new Contexte(bourse.listerTitres(), bourse.historiques(),
                        bourse.compteGrosPorteur(jeton), alea);
                List<Decision> decisions = strategie.decider(ctx);
                for (Decision d : decisions) {
                    journal.accept("  " + Affichage.executionSimple(
                            bourse.ordreGrosPorteur(jeton, d.code(), d.sens(), d.quantite())) + " — " + d.motif());
                }
                if (!decisions.isEmpty()) {
                    journal.accept(String.format(">>> Valeur totale %s",
                            Affichage.euros(bourse.compteGrosPorteur(jeton).valeurTotale())));
                }
                pause(2000 + alea.nextInt(1500), continuer);
            } catch (BourseException e) {
                journal.accept("Ordre refusé : " + e.getMessage());
                pause(3000, continuer);
            } catch (RemoteException e) {
                journal.accept("Marché injoignable : " + e.getMessage());
                pause(5000, continuer);
            }
        }
        journal.accept(">>> Stratégie automatique arrêtée.");
    }

    /** Attente interrompue dès que {@code continuer} devient faux. */
    private static void pause(long ms, BooleanSupplier continuer) throws InterruptedException {
        long fin = System.currentTimeMillis() + ms;
        while (continuer.getAsBoolean() && System.currentTimeMillis() < fin) {
            Thread.sleep(Math.min(200, Math.max(1, fin - System.currentTimeMillis())));
        }
    }

    private void cycle(Consumer<String> journal, BooleanSupplier continuer)
            throws RemoteException, BourseException, InterruptedException {
        List<InfoTitre> titres = bourse.listerTitres();
        // Préférence pour les actions, plus volatiles ; parfois une obligation.
        List<InfoTitre> cibles = titres.stream()
                .filter(t -> alea.nextDouble() < 0.2 || t.type() == TypeTitre.ACTION).toList();
        InfoTitre cible = cibles.get(alea.nextInt(cibles.size()));
        int tranches = 4 + alea.nextInt(5);
        journal.accept(String.format(">>> %s accumule %s (%s) en %d tranches", nom, cible.code(), cible.libelle(), tranches));

        for (int i = 0; i < tranches && continuer.getAsBoolean(); i++) {
            EtatCompte etat = bourse.compteGrosPorteur(jeton);
            double cours = bourse.consulterTitre(cible.code()).cours();
            long quantite = (long) (etat.liquidites() * (0.03 + 0.03 * alea.nextDouble()) / cours);
            if (quantite > 0) {
                journal.accept("  " + Affichage.executionSimple(bourse.ordreGrosPorteur(jeton, cible.code(), Sens.ACHAT, quantite)));
            }
            pause(1500 + alea.nextInt(1500), continuer);
        }

        journal.accept(">>> Conservation de la position...");
        pause(6000 + alea.nextInt(6000), continuer);

        // On solde la position même si l'arrêt a été demandé, pour ne pas laisser le cours gonflé.
        long detenu = quantiteDetenue(cible.code());
        journal.accept(String.format(">>> %s distribue %d %s en %d tranches", nom, detenu, cible.code(), tranches));
        for (int i = 0; i < tranches && detenu > 0; i++) {
            long quantite = i == tranches - 1 ? detenu : detenu / (tranches - i);
            journal.accept("  " + Affichage.executionSimple(bourse.ordreGrosPorteur(jeton, cible.code(), Sens.VENTE, quantite)));
            detenu -= quantite;
            if (continuer.getAsBoolean()) {
                pause(1500 + alea.nextInt(1500), continuer);
            }
        }
        EtatCompte etat = bourse.compteGrosPorteur(jeton);
        journal.accept(String.format(">>> Fin de cycle — valeur totale %s", Affichage.euros(etat.valeurTotale())));
        pause(4000 + alea.nextInt(4000), continuer);
    }

    private long quantiteDetenue(String code) throws RemoteException, BourseException {
        return bourse.compteGrosPorteur(jeton).portefeuilles().stream()
                .flatMap(p -> p.positions().stream())
                .filter(p -> p.code().equals(code))
                .mapToLong(PositionInfo::quantite).sum();
    }

    private void afficher(ExecutionOrdre e) {
        System.out.println("  " + Affichage.execution(e));
    }

    // ------------------------------------------------------------------ mode manuel

    private void modeManuel() throws RemoteException {
        Scanner entree = new Scanner(System.in);
        while (true) {
            System.out.print("\n1. Cours   2. Mon compte   3. Acheter   4. Vendre   0. Quitter\nChoix : ");
            if (!entree.hasNextLine()) {
                return;
            }
            String choix = entree.nextLine().trim();
            try {
                switch (choix) {
                    case "1" -> System.out.print(Affichage.tableauCours(bourse.listerTitres()));
                    case "2" -> System.out.print(Affichage.compte(bourse.compteGrosPorteur(jeton)));
                    case "3", "4" -> {
                        System.out.print("Code du titre : ");
                        String code = entree.nextLine().trim().toUpperCase();
                        System.out.print("Quantité : ");
                        long quantite = Long.parseLong(entree.nextLine().trim());
                        Sens sens = choix.equals("3") ? Sens.ACHAT : Sens.VENTE;
                        afficher(bourse.ordreGrosPorteur(jeton, code, sens, quantite));
                    }
                    case "0" -> {
                        return;
                    }
                    default -> System.out.println("Choix invalide.");
                }
            } catch (BourseException e) {
                System.out.println("Refusé : " + e.getMessage());
            } catch (NumberFormatException e) {
                System.out.println("Quantité invalide.");
            }
        }
    }
}
