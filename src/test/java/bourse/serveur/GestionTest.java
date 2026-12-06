package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EngagementTerme;
import bourse.commun.EtatCompte;
import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;
import bourse.commun.ParametresGestion;
import bourse.commun.ProfilGestion;
import bourse.commun.ResumeCompte;
import bourse.commun.Sens;
import bourse.commun.SessionExpiree;
import bourse.protocole.EnTete;
import bourse.protocole.Reponse;
import bourse.protocole.Requete;
import bourse.protocole.Statut;
import bourse.protocole.TraceRequete;
import bourse.protocole.TypeRequete;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.rmi.server.UnicastRemoteObject;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Gestion des comptes : protocole, virements, découvert, alertes, terme, clôture")
class GestionTest {

    private static final double EPS = 1e-6;

    private Marche marche;
    private Banque alpha;
    private Banque nord;
    private Reglages reglages;
    private Administration admin;

    @BeforeEach
    void preparer() throws Exception {
        marche = new Marche(60_000, Calendrier.JOURS_PAR_AN); // cotation pilotée à la main
        marche.ajouterTitre(new Action("NEXA", "Nexa", 100, 0.0001, 10_000_000));
        alpha = new Banque("Alpha", marche, 0.002, 1.5);
        nord = new Banque("Nord", marche, 0.002, 1.5);
        alpha.accorderDecouvertMaximum(2_000);
        nord.accorderDecouvertMaximum(2_000);
        Banque.relier(List.of(alpha, nord));
        reglages = new Reglages();
        reglages.modifier(new ParametresGestion(3, 2, 1_000));
        alpha.utiliser(reglages);
        nord.utiliser(reglages);
        admin = new Administration(List.of(alpha, nord), marche, reglages, List.of(), "admin-secret", 0);
    }

    @AfterEach
    void nettoyer() throws Exception {
        alpha.arreter();
        nord.arreter();
        marche.arreter();
        UnicastRemoteObject.unexportObject(admin, true);
        UnicastRemoteObject.unexportObject(alpha, true);
        UnicastRemoteObject.unexportObject(nord, true);
        UnicastRemoteObject.unexportObject(marche, true);
    }

    private String client(Banque b, String id, double depot) throws BourseException {
        b.ouvrirCompte(id, "Client " + id, "mdp-" + id, depot);
        return b.connecter(id, "mdp-" + id);
    }

    /** Fait avancer le marché d'un jour de bourse et passe le relais aux banques. */
    private void jour() {
        marche.pasDeCotation();
        alpha.traiterPas(marche.pas(), List.of());
        nord.traiterPas(marche.pas(), List.of());
    }

    private static boolean recu(List<MessageClient> messages, NatureMessage nature) {
        return messages.stream().anyMatch(m -> m.nature() == nature);
    }

    // ------------------------------------------------------------------ protocole à en-tête

    @Test
    @DisplayName("Une requête à en-tête reçoit une réponse au même numéro, avec son statut")
    void protocole() throws Exception {
        String jeton = client(alpha, "alice", 1_000);
        Requete depot = Requete.de(TypeRequete.DEPOT, jeton, "test").avec("montant", 250.0).fin();
        Reponse r = alpha.traiterLocal(depot, "local");
        assertEquals(Statut.OK, r.entete().statut());
        assertEquals(depot.entete().numero(), r.entete().numero());
        assertEquals(1_250, alpha.consulterCompte(jeton).liquidites(), EPS);

        assertEquals(Statut.SESSION_EXPIREE,
                alpha.traiterLocal(Requete.de(TypeRequete.DEPOT, null, "test").avec("montant", 1.0).fin(), "local")
                        .entete().statut(), "requête authentifiée sans jeton");
        assertEquals(Statut.REFUS,
                alpha.traiterLocal(Requete.de(TypeRequete.RETRAIT, jeton, "test").fin(), "local").entete().statut(),
                "paramètre manquant");
        Requete futur = new Requete(new EnTete(99, TypeRequete.COURS, 1, "test", null, 0), Map.of());
        assertEquals(Statut.REFUS, alpha.traiterLocal(futur, "local").entete().statut(), "version inconnue");
        assertEquals(Statut.REFUS, alpha.traiterLocal(null, "local").entete().statut());

        List<TraceRequete> journal = alpha.journal();
        assertFalse(journal.isEmpty());
        assertTrue(journal.stream().allMatch(t -> t.entete().jeton() == null || t.entete().jeton().equals("•••")),
                "le journal ne garde jamais le jeton");
    }

    @Test
    @DisplayName("Consultation : situation et 10 dernières opérations, les plus récentes d'abord")
    void consultation() throws Exception {
        String jeton = client(alpha, "alice", 1_000);
        for (int i = 1; i <= 12; i++) {
            alpha.deposer(jeton, i);
        }
        var c = alpha.consulter(jeton);
        assertEquals(10, c.dernieresOperations().size());
        assertEquals(12, c.dernieresOperations().get(0).montant(), EPS);
        assertEquals(1_000 + 78, c.etat().liquidites(), EPS);
    }

    // ------------------------------------------------------------------ virements

    @Test
    @DisplayName("Un virement vers une autre banque débite, crédite et prévient le destinataire")
    void virement() throws Exception {
        String a = client(alpha, "alice", 1_000);
        String c = client(nord, "claire", 100);
        alpha.virer(a, "Nord", "claire", 300, "Loyer");
        assertEquals(700, alpha.consulterCompte(a).liquidites(), EPS);
        assertEquals(400, nord.consulterCompte(c).liquidites(), EPS);
        assertTrue(recu(nord.messages(c), NatureMessage.VIREMENT_RECU));

        assertThrows(BourseException.class, () -> alpha.virer(a, "Nord", "claire", 5_000, null), "solde insuffisant");
        assertThrows(BourseException.class, () -> alpha.virer(a, "Alpha", "alice", 10, null), "vers soi-même");
        assertThrows(BourseException.class, () -> alpha.virer(a, "Nord", "inconnu", 10, null));
        assertThrows(BourseException.class, () -> alpha.virer(a, "Banque fantôme", "claire", 10, null));
        assertEquals(700, alpha.consulterCompte(a).liquidites(), EPS, "les refus ne débitent rien");
    }

    // ------------------------------------------------------------------ gestion différenciée

    @Test
    @DisplayName("Le découvert autorisé permet de passer sous zéro, dans la limite fixée par la banque")
    void decouvert() throws Exception {
        String j = client(alpha, "bob", 500);
        assertThrows(BourseException.class, () -> alpha.retirer(j, 600), "sans découvert");
        assertThrows(BourseException.class,
                () -> alpha.definirProfil(j, new ProfilGestion(5_000, false, 0, 1, "Principal")),
                "au-delà du plafond de la banque");
        alpha.definirProfil(j, new ProfilGestion(1_000, false, 0, 1, "Principal"));
        alpha.retirer(j, 1_400);
        EtatCompte e = alpha.consulterCompte(j);
        assertEquals(-900, e.liquidites(), EPS);
        assertEquals(1_000, e.decouvertAutorise(), EPS);
        assertThrows(BourseException.class, () -> alpha.retirer(j, 200), "découvert dépassé");
    }

    @Test
    @DisplayName("Virement automatique : la banque vend des titres du portefeuille quand le compte passe sous le seuil")
    void virementAutomatique() throws Exception {
        String j = client(alpha, "bob", 10_000);
        alpha.acheter(j, null, "NEXA", 90);
        double avant = alpha.consulterCompte(j).liquidites();
        assertTrue(avant < 2_000);
        alpha.definirProfil(j, new ProfilGestion(0, true, 2_000, 5_000, "Principal"));
        assertThrows(BourseException.class,
                () -> alpha.definirProfil(j, new ProfilGestion(0, true, 5_000, 2_000, "Principal")),
                "cible sous le seuil");

        alpha.traiterPas(marche.pas(), List.of());
        EtatCompte e = alpha.consulterCompte(j);
        assertTrue(e.liquidites() >= 4_900, "liquidités remontées vers 5 000 € : " + e.liquidites());
        assertTrue(e.portefeuilles().get(0).positions().get(0).quantite() < 90);
        assertTrue(recu(alpha.messages(j), NatureMessage.VIREMENT_AUTOMATIQUE));
    }

    // ------------------------------------------------------------------ alertes N / M et administration

    @Test
    @DisplayName("Débiteur depuis N jours : alerte au client, puis fermeture par l'administration")
    void debiteurFerme() throws Exception {
        String j = client(alpha, "bob", 100);
        alpha.definirProfil(j, new ProfilGestion(1_000, false, 0, 1, "Principal"));
        alpha.retirer(j, 600);
        String jetonAdmin = admin.connecter("admin-secret");
        assertThrows(BourseException.class, () -> admin.connecter("faux"));

        jour();
        assertEquals(List.of(), admin.fermerComptesNegatifs(jetonAdmin), "pas encore N jours");
        assertThrows(BourseException.class, () -> admin.fermerCompte(jetonAdmin, "Alpha", "bob"));
        jour();
        jour();
        jour();
        assertTrue(recu(alpha.messages(j), NatureMessage.ALERTE_DECOUVERT));
        ResumeCompte r = admin.comptes(jetonAdmin).stream().filter(c -> c.identifiant().equals("bob")).findFirst()
                .orElseThrow();
        assertTrue(r.fermable());
        assertTrue(r.joursDebiteur() >= 3);

        List<String> fermes = admin.fermerComptesNegatifs(jetonAdmin);
        assertEquals(1, fermes.size());
        assertTrue(admin.comptes(jetonAdmin).stream().anyMatch(c -> c.identifiant().equals("bob") && c.clos()));
        assertThrows(SessionExpiree.class, () -> alpha.consulterCompte(j), "session fermée avec le compte");
        assertThrows(BourseException.class, () -> alpha.connecter("bob", "mdp-bob"));
        assertThrows(BourseException.class, () -> alpha.inscrire("bob", "Bob", "mot-de-passe-1"),
                "un identifiant clos n'est pas réattribué");
    }

    @Test
    @DisplayName("Solde au-dessus du seuil sans opération depuis M jours : alerte d'inactivité, une seule fois")
    void inactivite() throws Exception {
        String riche = client(alpha, "riche", 50_000);
        String modeste = client(alpha, "modeste", 500);
        for (int i = 0; i < 4; i++) {
            jour();
        }
        List<MessageClient> m = alpha.messages(riche);
        assertEquals(1, m.stream().filter(x -> x.nature() == NatureMessage.ALERTE_INACTIVITE).count());
        assertFalse(recu(alpha.messages(modeste), NatureMessage.ALERTE_INACTIVITE), "sous le seuil");
        assertTrue(alpha.messages(riche).stream().anyMatch(x -> !x.lu()));
        alpha.marquerMessagesLus(riche);
        assertTrue(alpha.messages(riche).stream().allMatch(MessageClient::lu));
    }

    @Test
    @DisplayName("Règles de l'administration : bornes contrôlées, accès protégé")
    void reglages() throws Exception {
        String jeton = admin.connecter("admin-secret");
        assertThrows(BourseException.class, () -> admin.modifierParametres(jeton, new ParametresGestion(0, 5, 10)));
        admin.modifierParametres(jeton, new ParametresGestion(7, 9, 2_500));
        assertEquals(7, admin.parametres(jeton).joursDecouvertMax());
        assertEquals(9, reglages.parametres().joursInactivite());
        assertThrows(BourseException.class, () -> admin.parametres("jeton-invente"));
        admin.deconnecter(jeton);
        assertThrows(BourseException.class, () -> admin.comptes(jeton));
    }

    // ------------------------------------------------------------------ ordres à terme

    @Test
    @DisplayName("Ordre à terme : titres livrés aussitôt, espèces réglées à la fin du mois simulé")
    void terme() throws Exception {
        String j = client(alpha, "alice", 10_000);
        EngagementTerme e = alpha.ordreATerme(j, null, "NEXA", Sens.ACHAT, 10);
        assertTrue(e.montant() < 0);
        assertEquals("2026-01", e.echeance());
        EtatCompte etat = alpha.consulterCompte(j);
        assertEquals(10_000, etat.liquidites(), EPS, "rien n'est payé avant l'échéance");
        assertEquals(10, etat.portefeuilles().get(0).positions().get(0).quantite());
        assertEquals(1, etat.engagements().size());
        assertTrue(etat.disponible() < 10_000, "l'engagement réduit le disponible");

        while (!Calendrier.finDeMois(marche.pas())) {
            assertEquals(10_000, alpha.consulterCompte(j).liquidites(), EPS);
            jour();
        }
        etat = alpha.consulterCompte(j);
        assertEquals(10_000 + e.montant(), etat.liquidites(), EPS);
        assertTrue(etat.engagements().isEmpty());
        assertTrue(recu(alpha.messages(j), NatureMessage.REGLEMENT_TERME));
    }

    // ------------------------------------------------------------------ clôture

    @Test
    @DisplayName("Clôture à la demande du client : mot de passe, titres vendus et solde positif exigés")
    void cloture() throws Exception {
        String j = client(nord, "claire", 2_000);
        nord.acheter(j, null, "NEXA", 5);
        assertThrows(BourseException.class, () -> nord.cloturer(j, "mauvais"));
        assertThrows(BourseException.class, () -> nord.cloturer(j, "mdp-claire"), "titres encore détenus");
        nord.vendre(j, null, "NEXA", 5);
        nord.cloturer(j, "mdp-claire");
        assertThrows(SessionExpiree.class, () -> nord.consulterCompte(j));
        String jeton = admin.connecter("admin-secret");
        assertTrue(admin.comptes(jeton).stream().anyMatch(c -> c.identifiant().equals("claire") && c.clos()));
    }

    // ------------------------------------------------------------------ calendrier, catalogue, fonctions

    @Test
    @DisplayName("Calendrier simulé : un pas = un jour ouvré, fin de mois repérée")
    void calendrier() {
        assertEquals(LocalDate.of(2026, 1, 2), Calendrier.date(0));
        assertEquals(LocalDate.of(2026, 1, 5), Calendrier.date(1), "le week-end est sauté");
        long p = 0;
        while (!Calendrier.finDeMois(p)) {
            p++;
        }
        assertEquals(LocalDate.of(2026, 1, 30), Calendrier.date(p));
        assertEquals(YearMonth.of(2026, 2), Calendrier.mois(p + 1));
        assertNotNull(Calendrier.simulee(p).libelle());
    }

    @Test
    @DisplayName("Catalogue : catégories extensibles et fonctions paramétriques lues depuis le fichier")
    void catalogue() throws Exception {
        List<Titre> titres = Catalogue.charger(null);
        assertEquals(12, titres.size());
        assertTrue(titres.stream().anyMatch(t -> t instanceof MatierePremiere));
        assertTrue(titres.stream().anyMatch(t -> t instanceof Obligation));

        Titre or = Catalogue.titre("matiere ; XAU ; Or test ; cours=2000 ; volatilite=0.01 ; liquidite=1000 ;"
                + " unite=once ; fonction=cycle(0.05, 60, 0, 0.001)");
        assertTrue(or instanceof MatierePremiere);
        assertTrue(or.fonction() instanceof Fonctions.Cycle);
        assertThrows(IllegalArgumentException.class, () -> Catalogue.titre("immobilier ; IMMO ; Pierre ; cours=1"));
        assertThrows(IllegalArgumentException.class, () -> Fonctions.lire("cycle(1, 2)"));
        assertThrows(IllegalArgumentException.class, () -> Fonctions.lire("inconnue(1)"));

        // Nouvelle catégorie enregistrée sans toucher au reste du serveur.
        Catalogue.CATEGORIES.put("indice", (code, libelle, p) -> new Action(code, libelle, p.nombre("cours"), 0.001, 1_000));
        try {
            assertEquals("CAC", Catalogue.titre("indice ; CAC ; Indice test ; cours=7500").getCode());
        } finally {
            Catalogue.CATEGORIES.remove("indice");
        }
    }
}
