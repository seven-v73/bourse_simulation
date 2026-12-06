package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.Consultation;
import bourse.commun.InfoTitre;
import bourse.commun.MessageClient;
import bourse.commun.Operation;
import bourse.commun.ParametresGestion;
import bourse.commun.ProfilGestion;
import bourse.commun.ResumeCompte;
import bourse.espace.EspaceTuples;
import bourse.porteur.ActiviteGrosPorteur;
import bourse.porteur.strategie.Strategies;
import bourse.protocole.Reponse;
import bourse.protocole.Requete;
import bourse.protocole.Statut;
import bourse.protocole.TypeRequete;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Étape de base du sujet : simulation <b>locale</b> dans une seule JVM, sans registre RMI
 * ni base de données. Plusieurs activités (fils) tournent en même temps :
 * <ul>
 *   <li>les activités des banques (file de requêtes, gestionnaires de banque) ;</li>
 *   <li>l'activité de cotation (horloge et gestionnaires de valeur, via l'espace de tuples) ;</li>
 *   <li>une activité de <b>gestion</b> qui liste les comptes et ferme ceux qui sont
 *       négatifs depuis N jours ;</li>
 *   <li>une activité par <b>client</b>, qui envoie des requêtes à en-tête à sa banque
 *       (ouverture, dépôts, retraits, virements, achats, ventes, consultation...).</li>
 * </ul>
 * Chaque requête est affichée avec son en-tête et le statut de la réponse.
 *
 * <pre>java -jar bourse.jar local [durée_s] [période_ms] [clients]</pre>
 */
public final class SimulationLocale {

    private static final PrintStream SORTIE = System.out;
    private static final Object VERROU_SORTIE = new Object();

    private final long periodeMs;
    private final int nombreClients;
    private final List<Banque> banques = new ArrayList<>();
    private final List<Thread> activites = new ArrayList<>();
    private final List<ActiviteGrosPorteur> robots = new ArrayList<>();
    private Marche marche;
    private EspaceTuples espace;
    private Administration administration;
    private volatile boolean arrete;
    private String motDePasse;

    public SimulationLocale(long periodeMs, int nombreClients) {
        this.periodeMs = periodeMs;
        this.nombreClients = nombreClients;
    }

    public static void main(String[] args) throws Exception {
        long duree = args.length > 0 ? Long.parseLong(args[0]) : 60;
        long periode = args.length > 1 ? Long.parseLong(args[1]) : 400;
        int clients = args.length > 2 ? Integer.parseInt(args[2]) : 5;
        SimulationLocale s = new SimulationLocale(periode, Math.max(1, Math.min(clients, 20)));
        s.demarrer();
        try {
            Thread.sleep(TimeUnit.SECONDS.toMillis(duree));
        } finally {
            s.arreter();
        }
        s.bilan();
        System.exit(0);
    }

    /** Monte le marché, les banques et les activités, puis les lance. */
    public void demarrer() throws Exception {
        marche = new Marche(periodeMs, Calendrier.JOURS_PAR_AN);
        for (Titre t : Catalogue.charger(null)) {
            marche.ajouterTitre(t);
        }
        espace = new EspaceTuples();
        marche.utiliserEspace(espace);
        Banque alpha = new Banque("BanqueAlpha", marche, 0.0020, 1.50);
        Banque nord = new Banque("CreditNord", marche, 0.0035, 1.00);
        alpha.accorderDecouvertMaximum(5_000);
        nord.accorderDecouvertMaximum(2_000);
        banques.add(alpha);
        banques.add(nord);
        Banque.relier(banques);

        // Règles courtes pour voir les alertes et les fermetures en quelques dizaines de secondes.
        Reglages reglages = new Reglages();
        reglages.modifier(new ParametresGestion(4, 6, 8_000));
        for (Banque b : banques) {
            b.utiliser(reglages);
        }
        robots.add(new ActiviteGrosPorteur("Fonds Titan", Strategies.creer("Accumulation / distribution"), espace,
                marche, () -> marche.ouvrirSessionRobot("Fonds Titan", 20_000_000), Math.max(800, periodeMs * 2)));
        motDePasse = Administration.motDePasseAleatoire();
        administration = new Administration(banques, marche, reglages, robots, motDePasse, 0);

        marche.demarrer();
        for (Banque b : banques) {
            b.demarrerGestionnaire(espace);
        }
        robots.forEach(r -> r.demarrer(true));

        afficher("Simulation locale : %d titres, banques %s, cotation toutes les %d ms (1 pas = 1 jour de bourse)",
                marche.titres().size(), banques.stream().map(Banque::getNom).toList(), periodeMs);
        ParametresGestion regles = reglages.parametres();
        afficher("Règles : N = %d jours (fermeture des comptes négatifs), M = %d jours (inactivité), seuil %,.0f €",
                regles.joursDecouvertMax(), regles.joursInactivite(), regles.seuilInactivite());

        CountDownLatch prets = new CountDownLatch(nombreClients);
        Profil[] profils = Profil.values();
        for (int i = 0; i < nombreClients; i++) {
            Profil p = profils[i % profils.length];
            Banque b = banques.get(i % banques.size());
            String id = p.prefixe + (i + 1);
            lancer("client-" + id, new ActiviteClient(id, p, b, prets));
        }
        prets.await(10, TimeUnit.SECONDS);
        lancer("gestion", this::gestion);
    }

    private void lancer(String nom, Runnable r) {
        Thread t = new Thread(r, nom);
        t.setDaemon(true);
        activites.add(t);
        t.start();
    }

    public void arreter() {
        arrete = true;
        activites.forEach(Thread::interrupt);
        robots.forEach(ActiviteGrosPorteur::arreter);
        banques.forEach(Banque::arreter);
        if (marche != null) {
            marche.arreter();
        }
        if (espace != null) {
            espace.arreter();
        }
    }

    // ------------------------------------------------------------------ activité de gestion

    /** Activité de gestion de la base des comptes : liste périodique et fermeture des comptes négatifs. */
    private void gestion() {
        try {
            String jeton = administration.connecter(motDePasse);
            while (!arrete) {
                Thread.sleep(periodeMs * 5);
                List<ResumeCompte> comptes = administration.comptes(jeton);
                StringBuilder sb = new StringBuilder();
                sb.append(String.format(Locale.FRANCE, "%-11s %-12s %12s %12s %8s %8s  %s%n",
                        "Banque", "Compte", "Liquidités", "Valeur", "Débiteur", "Inactif", "État"));
                for (ResumeCompte c : comptes) {
                    sb.append(String.format(Locale.FRANCE, "%-11s %-12s %,12.2f %,12.2f %8s %8d  %s%n",
                            c.banque(), c.identifiant(), c.liquidites(), c.valeurTotale(),
                            c.joursDebiteur() < 0 ? "-" : c.joursDebiteur() + " j", c.joursInactivite(),
                            c.clos() ? "clos (" + c.cloture() + ")" : c.fermable() ? "À FERMER" : "ouvert"));
                }
                afficher("[gestion] %s — %d comptes%n%s", marche.calendrier().libelle(), comptes.size(),
                        sb.toString().stripTrailing());
                List<String> fermes = administration.fermerComptesNegatifs(jeton);
                if (!fermes.isEmpty()) {
                    afficher("[gestion] Comptes négatifs depuis N jours fermés : %s", fermes);
                }
            }
        } catch (InterruptedException e) {
            // fin de la simulation
        } catch (BourseException e) {
            afficher("[gestion] Erreur : %s", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ activités des clients

    /** Comportements des clients simulés. */
    private enum Profil {
        /** Achète et vend des titres, consulte son compte. */
        INVESTISSEUR("inv", 40_000, 0),
        /** Retire plus qu'il ne dépose, avec un découvert autorisé : passe débiteur et finit fermé. */
        DEPENSIER("dep", 0, 1_500),
        /** Gros solde, aucune opération : reçoit l'alerte d'inactivité. */
        DORMANT("dor", 25_000, 0),
        /** Vire régulièrement de l'argent à d'autres clients, éventuellement dans l'autre banque. */
        GENEREUX("gen", 15_000, 0);

        final String prefixe;
        final double depotInitial;
        final double decouvert;

        Profil(String prefixe, double depotInitial, double decouvert) {
            this.prefixe = prefixe;
            this.depotInitial = depotInitial;
            this.decouvert = decouvert;
        }
    }

    private final List<String[]> annuaire = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Activité d'un client : toutes ses opérations sont des requêtes à en-tête envoyées à sa banque. */
    private final class ActiviteClient implements Runnable {

        private final String identifiant;
        private final Profil profil;
        private final Banque banque;
        private final CountDownLatch pret;
        private final Random alea = new Random();
        private String jeton;
        private long dernierMessage;
        /** Titres achetés (codes), pour ne vendre que ce que le client détient. */
        private final List<String> detenus = new ArrayList<>();

        ActiviteClient(String identifiant, Profil profil, Banque banque, CountDownLatch pret) {
            this.identifiant = identifiant;
            this.profil = profil;
            this.banque = banque;
            this.pret = pret;
        }

        @Override
        public void run() {
            try {
                ouvrir();
            } finally {
                pret.countDown();
            }
            if (jeton == null) {
                return;
            }
            try {
                while (!arrete) {
                    // Environ une opération par jour de bourse simulé.
                    Thread.sleep(periodeMs / 2 + alea.nextInt((int) Math.max(1, periodeMs)));
                    if (!tour()) {
                        return;
                    }
                    lireMessages();
                }
            } catch (InterruptedException e) {
                // fin de la simulation
            }
        }

        private void ouvrir() {
            Reponse r = envoyer(Requete.de(TypeRequete.OUVERTURE, null, emetteur())
                    .avec("identifiant", identifiant)
                    .avec("nom", "Client " + identifiant)
                    .avec("motDePasse", "mdp-" + identifiant + "-local"));
            if (!r.ok()) {
                return;
            }
            jeton = (String) r.contenu();
            annuaire.add(new String[]{banque.getNom(), identifiant});
            if (profil.depotInitial > 0) {
                envoyer(requete(TypeRequete.DEPOT).avec("montant", profil.depotInitial));
            }
            if (profil.decouvert > 0) {
                envoyer(requete(TypeRequete.MODIFIER_PROFIL).avec("profil",
                        new ProfilGestion(profil.decouvert, false, 1_000, 5_000, "Principal")));
            }
        }

        /** Un tour d'activité ; rend faux si le compte n'est plus utilisable (clôturé). */
        private boolean tour() {
            Reponse r = switch (profil) {
                case INVESTISSEUR -> investir();
                case DEPENSIER -> depenser();
                case DORMANT -> alea.nextInt(12) == 0 ? consulter() : null;
                case GENEREUX -> donner();
            };
            if (r != null && r.entete().statut() == Statut.SESSION_EXPIREE) {
                annuaire.removeIf(a -> a[1].equals(identifiant));
                afficher("[client %s] Session refusée : compte fermé ou session expirée, fin de l'activité.",
                        identifiant);
                return false;
            }
            return true;
        }

        private Reponse investir() {
            int choix = alea.nextInt(10);
            if (choix < 2) {
                return consulter();
            }
            if (choix < 6 || detenus.isEmpty()) {
                List<InfoTitre> cours = marche.listerTitres();
                InfoTitre t = cours.get(alea.nextInt(cours.size()));
                long q = Math.max(1, (long) (2_000 / Math.max(1, t.cours())));
                Reponse r = envoyer(requete(TypeRequete.ACHAT).avec("portefeuille", "Principal")
                        .avec("code", t.code()).avec("quantite", q));
                if (r.ok() && !detenus.contains(t.code())) {
                    detenus.add(t.code());
                }
                return r;
            }
            String code = detenus.get(alea.nextInt(detenus.size()));
            Reponse r = envoyer(requete(TypeRequete.VENTE).avec("portefeuille", "Principal")
                    .avec("code", code).avec("quantite", 1L + alea.nextInt(5)));
            if (!r.ok()) {
                detenus.remove(code); // ligne épuisée
            }
            return r;
        }

        private Reponse depenser() {
            int choix = alea.nextInt(10);
            if (choix < 1) {
                return consulter();
            }
            if (choix < 3) {
                return envoyer(requete(TypeRequete.DEPOT).avec("montant", 100.0 + alea.nextInt(200)));
            }
            return envoyer(requete(TypeRequete.RETRAIT).avec("montant", 300.0 + alea.nextInt(500)));
        }

        private Reponse donner() {
            if (alea.nextInt(4) == 0) {
                return consulter();
            }
            List<String[]> autres = annuaire.stream().filter(a -> !a[1].equals(identifiant)).toList();
            if (autres.isEmpty()) {
                return null;
            }
            String[] dest = autres.get(alea.nextInt(autres.size()));
            return envoyer(requete(TypeRequete.VIREMENT).avec("banque", dest[0]).avec("identifiant", dest[1])
                    .avec("montant", 50.0 + alea.nextInt(450)).avec("motif", "Remboursement"));
        }

        /** Consultation : situation et 10 dernières opérations. */
        private Reponse consulter() {
            Reponse r = envoyer(requete(TypeRequete.CONSULTATION));
            if (r.ok() && r.contenu() instanceof Consultation c) {
                StringBuilder sb = new StringBuilder();
                for (Operation o : c.dernieresOperations()) {
                    sb.append(String.format(Locale.FRANCE, "%n      %s  %-44s %,11.2f €",
                            o.date().toLocalTime().withNano(0), tronquer(o.libelle(), 44), o.montant()));
                }
                afficher("[client %s] Liquidités %,.2f €, valeur totale %,.2f € — 10 dernières opérations :%s",
                        identifiant, c.etat().liquidites(), c.etat().valeurTotale(), sb);
            }
            return r;
        }

        @SuppressWarnings("unchecked")
        private void lireMessages() {
            Reponse r = envoyer(requete(TypeRequete.MESSAGES), false);
            if (!r.ok() || r.contenu() == null) {
                return;
            }
            for (MessageClient m : (List<MessageClient>) r.contenu()) {
                if (m.id() > dernierMessage) {
                    dernierMessage = m.id();
                    afficher("[client %s] ✉ %s (%s) : %s", identifiant, m.titre(), m.dateSimulee(), m.texte());
                }
            }
        }

        private String emetteur() {
            return "client " + identifiant;
        }

        private Requete.Constructeur requete(TypeRequete type) {
            return Requete.de(type, jeton, emetteur());
        }

        private Reponse envoyer(Requete.Constructeur c) {
            return envoyer(c, true);
        }

        private Reponse envoyer(Requete.Constructeur c, boolean tracer) {
            Requete req = c.fin();
            Reponse rep = banque.traiterLocal(req, "local");
            if (tracer) {
                afficher("[client %s] → %s : %s%s (%d µs)", identifiant, req.entete(), rep.entete().statut(),
                        rep.entete().message() == null ? "" : " — " + rep.entete().message(),
                        rep.entete().dureeMicros());
            }
            return rep;
        }
    }

    private static String tronquer(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }

    // ------------------------------------------------------------------ bilan

    private void bilan() {
        try {
            String jeton = administration.connecter(motDePasse);
            afficher("Bilan : %d requêtes journalisées (les %d dernières), %s",
                    administration.journal(jeton).size(), Banque.JOURNAL_MAX, marche.calendrier().libelle());
        } catch (BourseException e) {
            afficher("Bilan indisponible : %s", e.getMessage());
        }
    }

    private static void afficher(String format, Object... args) {
        synchronized (VERROU_SORTIE) {
            SORTIE.println(String.format(Locale.FRANCE, format, args));
        }
    }
}
