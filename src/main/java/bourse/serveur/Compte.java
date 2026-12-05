package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.ExecutionOrdre;
import bourse.commun.Operation;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compte titres : liquidités, portefeuilles et historique. Sert aux clients des banques
 * comme aux gros porteurs. Non synchronisé en interne : tout accès se fait sous
 * {@code synchronized (compte)} (ordre de verrouillage : compte, puis titre).
 */
public class Compte {

    public static final String PORTEFEUILLE_PRINCIPAL = "Principal";

    private final String titulaire;
    private double liquidites;
    private final Map<String, Portefeuille> portefeuilles = new LinkedHashMap<>();
    private final List<Operation> historique = new ArrayList<>();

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

    double getLiquidites() {
        return liquidites;
    }

    void crediter(double montant, String libelle) {
        liquidites += montant;
        historique.add(new Operation(LocalDateTime.now(), libelle, montant));
    }

    void debiter(double montant, String libelle) throws BourseException {
        if (montant > liquidites + 1e-9) {
            throw new BourseException(String.format("Solde insuffisant (%.2f € disponibles).", liquidites));
        }
        liquidites -= montant;
        historique.add(new Operation(LocalDateTime.now(), libelle, -montant));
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

    // ------------------------------------------------------------------ persistance

    /** Une ligne de portefeuille, telle qu'enregistrée en base. */
    record Ligne(String portefeuille, String code, long quantite, double prixRevient) {
    }

    /** Copie de l'état du compte, prise sous verrou et écrite plus tard par le fil d'écriture. */
    record Instantane(double liquidites, List<String> portefeuilles, List<Ligne> lignes, List<Operation> nouvelles) {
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

    Instantane instantane() {
        List<Ligne> lignes = new ArrayList<>();
        portefeuilles.forEach((nom, p) -> p.positions().forEach((code, pos) ->
                lignes.add(new Ligne(nom, code, pos.quantite, pos.prixRevient))));
        List<Operation> nouvelles = List.copyOf(historique.subList(operationsEnregistrees, historique.size()));
        operationsEnregistrees = historique.size();
        return new Instantane(liquidites, List.copyOf(portefeuilles.keySet()), lignes, nouvelles);
    }

    /** Rechargement depuis la base : aucune de ces méthodes ne déclenche d'écriture. */
    void restaurer(double liquidites, List<Operation> operations) {
        this.liquidites = liquidites;
        historique.clear();
        historique.addAll(operations);
    }

    Portefeuille restaurerPortefeuille(String nom) {
        return portefeuilles.computeIfAbsent(nom, Portefeuille::new);
    }

    EtatCompte etat(Marche marche, String etablissement) {
        List<EtatPortefeuille> etats = new ArrayList<>();
        for (Portefeuille p : portefeuilles.values()) {
            etats.add(p.etat(marche));
        }
        return new EtatCompte(titulaire, etablissement, liquidites, etats);
    }
}
