package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.Evolution;
import bourse.commun.ExecutionOrdre;
import bourse.commun.Operation;
import bourse.commun.OrdreEnAttente;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private final long[] evolutionInstants = new long[EVOLUTION_MAX];
    private final double[] evolutionValeurs = new double[EVOLUTION_MAX];
    private int evolutionTaille;
    private int evolutionProchain;

    /** Base de données qui suit ce compte (null : compte en mémoire seulement). */
    private Persistance persistance;
    /** Identifiant de la ligne en base, attribué par le fil d'écriture. */
    volatile long idBase;
    /** Nombre d'opérations de l'historique déjà transmises à la base. */
    private int operationsEnregistrees;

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

    void debiter(long centimes, String libelle) throws BourseException {
        if (centimes > liquidites) {
            throw new BourseException(String.format("Solde insuffisant (%.2f € disponibles).", Centimes.euros(liquidites)));
        }
        liquidites -= centimes;
        historique.add(new Operation(LocalDateTime.now(), libelle, -Centimes.euros(centimes)));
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
        if (persistance != null) {
            persistance.accesModifie(this);
        }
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

    /** Copie de l'état du compte, prise sous verrou et écrite plus tard par le fil d'écriture. */
    record Instantane(long liquidites, List<String> portefeuilles, List<Ligne> lignes, List<Operation> nouvelles,
                      List<OrdreEnAttente> ordres) {
    }

    /**
     * @param dejaEnregistre vrai pour un compte relu en base (son historique y est déjà),
     *                       faux pour un nouveau compte (tout son historique est à écrire)
     */
    void suiviPar(Persistance p, boolean dejaEnregistre) {
        persistance = p;
        operationsEnregistrees = dejaEnregistre ? historique.size() : 0;
    }

    /** Signale la fin d'une opération : la base enregistre le nouvel état (appel sous verrou). */
    void enregistrer() {
        if (persistance != null) {
            persistance.compteModifie(this);
        }
    }

    void enregistrerOrdre(ExecutionOrdre e) {
        if (persistance != null) {
            persistance.ordreExecute(this, e);
        }
    }

    /** Attend que les écritures demandées soient sur disque (à appeler hors du verrou du compte). */
    void attendreEnregistrement() {
        Persistance p = persistance;
        if (p != null) {
            p.synchroniser();
        }
    }

    Instantane instantane() {
        List<Ligne> lignes = new ArrayList<>();
        portefeuilles.forEach((nom, p) -> p.positions().forEach((code, pos) ->
                lignes.add(new Ligne(nom, code, pos.quantite, pos.prixRevient))));
        List<Operation> nouvelles = List.copyOf(historique.subList(operationsEnregistrees, historique.size()));
        operationsEnregistrees = historique.size();
        return new Instantane(liquidites, List.copyOf(portefeuilles.keySet()), lignes, nouvelles, List.copyOf(ordres));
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
        return new EtatCompte(titulaire, etablissement, Centimes.euros(liquidites), etats, List.copyOf(ordres));
    }
}
