package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.DateSimulee;
import bourse.commun.EngagementTerme;
import bourse.commun.MessageClient;
import bourse.commun.NatureMessage;
import bourse.commun.ProfilGestion;
import bourse.commun.EnregistrementEnAttente;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.Evolution;
import bourse.commun.ExecutionOrdre;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;

/**
 * Compte titres : liquidités (en centimes), portefeuilles, historique, ordres
 * conditionnels en attente et évolution de la valeur. Sert aux clients des banques comme
 * aux gros porteurs. Non synchronisé en interne : tout accès se fait sous
 * {@code synchronized (compte)} (ordre de verrouillage : compte, puis titre).
 */
public class Compte {

    public static final String PORTEFEUILLE_PRINCIPAL = "Principal";
    /** Points d'évolution de la valeur conservés (en mémoire et en base). */
    static final int EVOLUTION_MAX = 360;

    private final String titulaire;
    private long liquidites;
    private final Map<String, Portefeuille> portefeuilles = new LinkedHashMap<>();
    private final List<Operation> historique = new ArrayList<>();
    private final List<OrdreEnAttente> ordres = new ArrayList<>();
    /** Mot de passe (null : compte sans accès direct, ou gros porteur d'une ancienne version). */
    private MotDePasse.Empreinte acces;

    // Gestion différenciée (montants en centimes).
    private long decouvert;
    private boolean virementAuto;
    private long seuilBas = 1_000_00;
    private long cible = 5_000_00;
    private String portefeuilleSource = PORTEFEUILLE_PRINCIPAL;

    /** Ordres à terme exécutés, à régler en fin de mois. */
    private final List<EngagementTerme> engagements = new ArrayList<>();

    /** Messagerie : messages de la banque, du plus ancien au plus récent. */
    private final List<MessageClient> messages = new ArrayList<>();
    private long numeroMessage;
    private long messagesLusJusqua;
    /** Plus grand numéro de message validé en base (fixé par le fil d'écriture). */
    volatile long messagesEnregistres;
    static final int MESSAGES_MAX = 200;

    /** Suivi par la banque, en pas de cotation : solde négatif depuis (-1 : créditeur), dernière opération. */
    private long negatifDepuis = -1;
    private long pasDerniereOperation = -1;
    private int tailleHistoriqueVue = -1;
    private boolean alerteDecouvertEnvoyee;
    private boolean alerteInactiviteEnvoyee;

    /** Clôture (null : compte ouvert). */
    private LocalDateTime clotureLe;
    private String motifCloture;

    private final long[] evolutionInstants = new long[EVOLUTION_MAX];
    private final double[] evolutionValeurs = new double[EVOLUTION_MAX];
    private int evolutionTaille;
    private int evolutionProchain;

    /** Base de données qui suit ce compte (null : compte en mémoire seulement). */
    private Persistance persistance;
    /** Identifiant de la ligne en base (0 : pas encore créée), fixé par le fil d'écriture après validation. */
    volatile long idBase;
    /** Ligne à créer en base pour un nouveau compte (null : compte relu en base). */
    private Inscription inscription;
    /** Nombre d'opérations de l'historique validées en base (fixé par le fil d'écriture après validation). */
    volatile int operationsEnregistrees;
    /** Ordres exécutés pas encore journalisés en base, dans l'ordre de leurs numéros. */
    private final List<ExecutionAJournaliser> executionsAJournaliser = new ArrayList<>();
    private long numeroExecution;
    /** Numéro de la dernière exécution journalisée en base (fixé par le fil d'écriture après validation). */
    volatile long executionsJournalisees;
    /** Dernière écriture demandée : comme elle contient tout l'état du compte, c'est elle qu'on attend. */
    private volatile Future<?> derniereEcriture;

    public Compte(String titulaire) {
        this.titulaire = titulaire;
        portefeuilles.put(PORTEFEUILLE_PRINCIPAL, new Portefeuille(PORTEFEUILLE_PRINCIPAL));
    }

    public String getTitulaire() {
        return titulaire;
    }

    /** Liquidités en centimes. */
    long liquidites() {
        return liquidites;
    }

    void crediter(long centimes, String libelle) {
        liquidites += centimes;
        historique.add(new Operation(LocalDateTime.now(), libelle, Centimes.euros(centimes)));
    }

    /** Débit dans la limite du disponible (liquidités, découvert autorisé, achats à terme déduits). */
    void debiter(long centimes, String libelle) throws BourseException {
        if (centimes > disponible()) {
            throw new BourseException(String.format("Solde insuffisant (%.2f € disponibles%s).",
                    Centimes.euros(Math.max(0, disponible())), decouvert > 0 ? ", découvert compris" : ""));
        }
        debiterForce(centimes, libelle);
    }

    /** Débit sans contrôle (règlement à terme, clôture) : le solde peut devenir négatif. */
    void debiterForce(long centimes, String libelle) {
        liquidites -= centimes;
        historique.add(new Operation(LocalDateTime.now(), libelle, -Centimes.euros(centimes)));
    }

    /** Montant utilisable, en centimes : liquidités + découvert autorisé − achats à terme non réglés. */
    long disponible() {
        return liquidites + decouvert + Math.min(0, soldeEngagements());
    }

    /** Somme des règlements à terme à venir, en centimes (négative si les achats l'emportent). */
    long soldeEngagements() {
        long s = 0;
        for (EngagementTerme e : engagements) {
            s += Centimes.de(e.montant());
        }
        return s;
    }

    /** Opération sans mouvement d'argent (ordre annulé...), pour garder une trace dans l'historique. */
    void noter(String libelle) {
        historique.add(new Operation(LocalDateTime.now(), libelle, 0));
    }

    Portefeuille portefeuille(String nom) throws BourseException {
        Portefeuille p = portefeuilles.get(nom == null || nom.isBlank() ? PORTEFEUILLE_PRINCIPAL : nom);
        if (p == null) {
            throw new BourseException("Portefeuille inconnu : " + nom);
        }
        return p;
    }

    void creerPortefeuille(String nom) throws BourseException {
        if (nom == null || nom.isBlank()) {
            throw new BourseException("Nom de portefeuille vide.");
        }
        if (nom.length() > 40) {
            throw new BourseException("Nom de portefeuille trop long (40 caractères au plus).");
        }
        if (portefeuilles.size() >= 20) {
            throw new BourseException("20 portefeuilles au plus par compte.");
        }
        if (portefeuilles.putIfAbsent(nom, new Portefeuille(nom)) != null) {
            throw new BourseException("Le portefeuille « " + nom + " » existe déjà.");
        }
    }

    /** Quantité d'un titre détenue, tous portefeuilles confondus. */
    long quantiteTotale(String code) {
        return portefeuilles.values().stream().mapToLong(p -> p.quantite(code)).sum();
    }

    List<Operation> historique() {
        return List.copyOf(historique);
    }

    // ------------------------------------------------------------------ mot de passe

    boolean aUnMotDePasse() {
        return acces != null;
    }

    boolean verifierMotDePasse(String motDePasse) {
        return acces != null && acces.verifier(motDePasse);
    }

    /**
     * Remplace l'empreinte (nouveau mot de passe, ou renforcement d'une ancienne empreinte
     * après une connexion réussie) et l'enregistre.
     */
    void definirMotDePasse(String motDePasse) {
        acces = MotDePasse.creer(motDePasse);
        enregistrer();
    }

    /** Après une connexion réussie : renforce l'empreinte si elle date d'un réglage plus faible. */
    void renforcerSiBesoin(String motDePasse) {
        if (acces != null && acces.aRenforcer()) {
            definirMotDePasse(motDePasse);
        }
    }

    MotDePasse.Empreinte acces() {
        return acces;
    }

    void restaurerAcces(MotDePasse.Empreinte empreinte) {
        acces = empreinte;
    }

    // ------------------------------------------------------------------ ordres en attente

    List<OrdreEnAttente> ordres() {
        return List.copyOf(ordres);
    }

    void ajouterOrdre(OrdreEnAttente o) throws BourseException {
        if (ordres.size() >= 20) {
            throw new BourseException("20 ordres en attente au plus : annulez-en avant d'en placer d'autres.");
        }
        ordres.add(o);
    }

    /** Retire l'ordre de la liste ; null s'il n'y est plus (déjà exécuté ou annulé). */
    OrdreEnAttente retirerOrdre(long id) {
        for (int i = 0; i < ordres.size(); i++) {
            if (ordres.get(i).id() == id) {
                return ordres.remove(i);
            }
        }
        return null;
    }

    boolean aDesOrdres() {
        return !ordres.isEmpty();
    }

    // ------------------------------------------------------------------ gestion différenciée

    ProfilGestion profil() {
        return new ProfilGestion(Centimes.euros(decouvert), virementAuto, Centimes.euros(seuilBas),
                Centimes.euros(cible), portefeuilleSource);
    }

    /** Applique un profil déjà validé par la banque. */
    void definirProfil(long decouvertCentimes, boolean auto, long seuil, long montantCible, String source) {
        decouvert = decouvertCentimes;
        virementAuto = auto;
        seuilBas = seuil;
        cible = montantCible;
        portefeuilleSource = source;
    }

    long decouvert() {
        return decouvert;
    }

    boolean virementAutomatiqueNecessaire() {
        return virementAuto && liquidites < seuilBas;
    }

    long cibleVirement() {
        return cible;
    }

    String portefeuilleSource() {
        return portefeuilleSource;
    }

    Map<String, Portefeuille> portefeuilles() {
        return java.util.Collections.unmodifiableMap(portefeuilles);
    }

    /** Vrai si aucun titre n'est détenu, dans aucun portefeuille. */
    boolean sansTitres() {
        return portefeuilles.values().stream().allMatch(p -> p.positions().isEmpty());
    }

    // ------------------------------------------------------------------ ordres à terme

    List<EngagementTerme> engagements() {
        return List.copyOf(engagements);
    }

    void ajouterEngagement(EngagementTerme e) {
        engagements.add(e);
    }

    /** Retire et rend les engagements dont l'échéance est atteinte (mois donné ou antérieur). */
    List<EngagementTerme> retirerEngagementsEchus(YearMonth mois) {
        List<EngagementTerme> echus = new ArrayList<>();
        engagements.removeIf(e -> {
            if (!YearMonth.parse(e.echeance()).isAfter(mois)) {
                echus.add(e);
                return true;
            }
            return false;
        });
        return echus;
    }

    // ------------------------------------------------------------------ messagerie

    /** Ajoute un message à la messagerie et le rend (pour le pousser aux postes connectés). */
    MessageClient ajouterMessage(NatureMessage nature, String titre, String texte, DateSimulee date) {
        MessageClient m = new MessageClient(++numeroMessage, LocalDateTime.now().withNano(0),
                date == null ? "" : date.libelle(), nature, titre, texte, false);
        messages.add(m);
        if (messages.size() > MESSAGES_MAX) {
            messages.remove(0);
        }
        return m;
    }

    /** Messages, les plus récents d'abord. */
    List<MessageClient> messages() {
        List<MessageClient> res = new ArrayList<>(messages.size());
        for (int i = messages.size() - 1; i >= 0; i--) {
            MessageClient m = messages.get(i);
            res.add(m.avecLu(m.id() <= messagesLusJusqua));
        }
        return res;
    }

    int messagesNonLus() {
        int n = 0;
        for (MessageClient m : messages) {
            if (m.id() > messagesLusJusqua) {
                n++;
            }
        }
        return n;
    }

    void marquerMessagesLus() {
        messagesLusJusqua = numeroMessage;
    }

    // ------------------------------------------------------------------ suivi par la banque

    /**
     * Suivi à chaque pas : date de la dernière opération et début du solde négatif.
     *
     * @return vrai si l'état suivi a changé (à enregistrer)
     */
    boolean suivre(long pas) {
        boolean change = false;
        if (tailleHistoriqueVue != historique.size()) {
            tailleHistoriqueVue = historique.size();
            if (pasDerniereOperation != pas) {
                pasDerniereOperation = pas;
                alerteInactiviteEnvoyee = false;
                change = true;
            }
        }
        if (liquidites < 0) {
            if (negatifDepuis < 0) {
                negatifDepuis = pas;
                change = true;
            }
        } else if (negatifDepuis >= 0) {
            negatifDepuis = -1;
            alerteDecouvertEnvoyee = false;
            change = true;
        }
        return change;
    }

    /** Jours de bourse depuis lesquels le solde est négatif (-1 : créditeur). */
    long joursDebiteur(long pas) {
        return negatifDepuis < 0 ? -1 : Math.max(0, pas - negatifDepuis);
    }

    long joursInactivite(long pas) {
        return pasDerniereOperation < 0 ? 0 : Math.max(0, pas - pasDerniereOperation);
    }

    boolean alerteDecouvertEnvoyee() {
        return alerteDecouvertEnvoyee;
    }

    void alerteDecouvertEnvoyee(boolean oui) {
        alerteDecouvertEnvoyee = oui;
    }

    boolean alerteInactiviteEnvoyee() {
        return alerteInactiviteEnvoyee;
    }

    void alerteInactiviteEnvoyee(boolean oui) {
        alerteInactiviteEnvoyee = oui;
    }

    // ------------------------------------------------------------------ clôture

    void clore(String motif) {
        clotureLe = LocalDateTime.now().withNano(0);
        motifCloture = motif;
        ordres.clear();
    }

    boolean clos() {
        return clotureLe != null;
    }

    LocalDateTime clotureLe() {
        return clotureLe;
    }

    String motifCloture() {
        return motifCloture;
    }

    // ------------------------------------------------------------------ évolution de la valeur

    void echantillonner(long instant, double valeur) {
        evolutionInstants[evolutionProchain] = instant;
        evolutionValeurs[evolutionProchain] = valeur;
        evolutionProchain = (evolutionProchain + 1) % EVOLUTION_MAX;
        evolutionTaille = Math.min(evolutionTaille + 1, EVOLUTION_MAX);
    }

    Evolution evolution() {
        long[] instants = new long[evolutionTaille];
        double[] valeurs = new double[evolutionTaille];
        int debut = (evolutionProchain - evolutionTaille + EVOLUTION_MAX) % EVOLUTION_MAX;
        for (int i = 0; i < evolutionTaille; i++) {
            instants[i] = evolutionInstants[(debut + i) % EVOLUTION_MAX];
            valeurs[i] = evolutionValeurs[(debut + i) % EVOLUTION_MAX];
        }
        return new Evolution(instants, valeurs);
    }

    // ------------------------------------------------------------------ persistance

    /** Une ligne de portefeuille, telle qu'enregistrée en base. */
    record Ligne(String portefeuille, String code, long quantite, double prixRevient) {
    }

    /** Ligne à créer dans la table des comptes, à la première écriture d'un nouveau compte. */
    record Inscription(String nature, String etablissement, String identifiant) {
    }

    /** Un ordre exécuté à journaliser, avec son numéro dans le compte et son heure. */
    record ExecutionAJournaliser(long numero, LocalDateTime date, ExecutionOrdre execution) {
    }

    /**
     * Copie de l'état du compte, prise sous verrou et écrite plus tard par le fil d'écriture.
     * Elle contient tout ce qui n'est pas encore validé en base : si une écriture échoue,
     * la suivante rattrape les opérations et exécutions manquantes.
     *
     * @param debutOperations rang, dans l'historique, de la première opération de {@code nouvelles}
     */
    record Instantane(String titulaire, Inscription inscription, MotDePasse.Empreinte acces, long liquidites,
                      List<String> portefeuilles, List<Ligne> lignes, int debutOperations, List<Operation> nouvelles,
                      List<OrdreEnAttente> ordres, List<ExecutionAJournaliser> executions, Gestion gestion,
                      List<EngagementTerme> engagements, List<MessageClient> nouveauxMessages) {
    }

    /** Champs de gestion et de suivi enregistrés dans la ligne du compte. */
    record Gestion(long decouvert, boolean virementAuto, long seuilBas, long cible, String portefeuilleSource,
                   long negatifDepuis, long pasDerniereOperation, boolean alerteDecouvert, boolean alerteInactivite,
                   long messagesLus, LocalDateTime clotureLe, String motifCloture) {
    }

    Gestion gestion() {
        return new Gestion(decouvert, virementAuto, seuilBas, cible, portefeuilleSource, negatifDepuis,
                pasDerniereOperation, alerteDecouvertEnvoyee, alerteInactiviteEnvoyee, messagesLusJusqua, clotureLe,
                motifCloture);
    }

    /** Rechargement des champs de gestion depuis la base. */
    void restaurerGestion(Gestion g) {
        decouvert = g.decouvert();
        virementAuto = g.virementAuto();
        seuilBas = g.seuilBas();
        cible = g.cible();
        portefeuilleSource = g.portefeuilleSource() == null ? PORTEFEUILLE_PRINCIPAL : g.portefeuilleSource();
        negatifDepuis = g.negatifDepuis();
        pasDerniereOperation = g.pasDerniereOperation();
        alerteDecouvertEnvoyee = g.alerteDecouvert();
        alerteInactiviteEnvoyee = g.alerteInactivite();
        messagesLusJusqua = g.messagesLus();
        clotureLe = g.clotureLe();
        motifCloture = g.motifCloture();
        tailleHistoriqueVue = historique.size();
    }

    void restaurerEngagement(EngagementTerme e) {
        engagements.add(e);
    }

    void restaurerMessage(MessageClient m) {
        messages.add(m);
        numeroMessage = Math.max(numeroMessage, m.id());
        messagesEnregistres = Math.max(messagesEnregistres, m.id());
        if (messages.size() > MESSAGES_MAX) {
            messages.remove(0);
        }
    }

    /**
     * @param nouvelle ligne à créer en base pour un nouveau compte (tout son historique est
     *                 à écrire), null pour un compte relu en base (son historique y est déjà)
     */
    void suiviPar(Persistance p, Inscription nouvelle) {
        persistance = p;
        inscription = nouvelle;
        operationsEnregistrees = nouvelle == null ? historique.size() : 0;
    }

    /** Signale la fin d'une opération : la base enregistre le nouvel état (appel sous verrou). */
    void enregistrer() {
        if (persistance != null) {
            derniereEcriture = persistance.compteModifie(this);
        }
    }

    /** Comme {@link #enregistrer()}, en journalisant aussi l'ordre exécuté (même transaction). */
    void enregistrer(ExecutionOrdre e) {
        if (persistance != null) {
            executionsAJournaliser.add(new ExecutionAJournaliser(++numeroExecution, LocalDateTime.now(), e));
        }
        enregistrer();
    }

    /**
     * Attend que l'état du compte soit validé en base (à appeler hors du verrou du compte).
     *
     * @throws EnregistrementEnAttente si la base a refusé l'écriture ou tarde trop : l'opération
     *                                 est appliquée mais pas confirmée, et sera réécrite
     */
    void attendreEnregistrement() throws EnregistrementEnAttente {
        Persistance p = persistance;
        if (p != null) {
            p.attendre(derniereEcriture);
        }
    }

    Instantane instantane() {
        List<Ligne> lignes = new ArrayList<>();
        portefeuilles.forEach((nom, p) -> p.positions().forEach((code, pos) ->
                lignes.add(new Ligne(nom, code, pos.quantite, pos.prixRevient))));
        int debut = Math.min(operationsEnregistrees, historique.size());
        List<Operation> nouvelles = List.copyOf(historique.subList(debut, historique.size()));
        long journalisees = executionsJournalisees;
        executionsAJournaliser.removeIf(x -> x.numero() <= journalisees);
        long messagesValides = messagesEnregistres;
        List<MessageClient> nouveauxMessages = messages.stream().filter(m -> m.id() > messagesValides).toList();
        return new Instantane(titulaire, inscription, acces, liquidites, List.copyOf(portefeuilles.keySet()), lignes,
                debut, nouvelles, List.copyOf(ordres), List.copyOf(executionsAJournaliser), gestion(),
                List.copyOf(engagements), nouveauxMessages);
    }

    /** Rechargement depuis la base : aucune de ces méthodes ne déclenche d'écriture. */
    void restaurer(long liquidites, List<Operation> operations) {
        this.liquidites = liquidites;
        historique.clear();
        historique.addAll(operations);
    }

    Portefeuille restaurerPortefeuille(String nom) {
        return portefeuilles.computeIfAbsent(nom, Portefeuille::new);
    }

    void restaurerOrdre(OrdreEnAttente o) {
        ordres.add(o);
    }

    EtatCompte etat(Marche marche, String etablissement) {
        List<EtatPortefeuille> etats = new ArrayList<>();
        for (Portefeuille p : portefeuilles.values()) {
            etats.add(p.etat(marche));
        }
        long pas = marche.pas();
        return new EtatCompte(titulaire, etablissement, Centimes.euros(liquidites), etats, List.copyOf(ordres),
                Centimes.euros(decouvert), List.copyOf(engagements), profil(), messagesNonLus(), joursDebiteur(pas),
                marche.calendrier());
    }
}
