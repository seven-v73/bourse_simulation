package bourse.commun;

import java.io.Serializable;
import java.util.List;

/**
 * Situation complète d'un client (ou d'un gros porteur) : liquidités, portefeuilles,
 * ordres conditionnels en attente, ordres à terme non réglés et gestion différenciée.
 * Les montants sont exacts au centime.
 *
 * @param decouvertAutorise  découvert accordé (0 : aucun)
 * @param engagements        ordres à terme exécutés, réglés à la fin du mois
 * @param profil             gestion différenciée (découvert, virement automatique)
 * @param messagesNonLus     messages de la banque pas encore consultés
 * @param joursDebiteur      jours de bourse depuis lesquels le solde est négatif (-1 : créditeur)
 * @param date               jour de bourse simulé
 */
public record EtatCompte(String titulaire, String etablissement, double liquidites,
                         List<EtatPortefeuille> portefeuilles, List<OrdreEnAttente> ordres,
                         double decouvertAutorise, List<EngagementTerme> engagements, ProfilGestion profil,
                         int messagesNonLus, long joursDebiteur, DateSimulee date) implements Serializable {

    /** Compte sans gestion différenciée (gros porteurs, tests). */
    public EtatCompte(String titulaire, String etablissement, double liquidites,
                      List<EtatPortefeuille> portefeuilles, List<OrdreEnAttente> ordres) {
        this(titulaire, etablissement, liquidites, portefeuilles, ordres, 0, List.of(), null, 0, -1, null);
    }

    public double valeurTitres() {
        return portefeuilles.stream().mapToDouble(EtatPortefeuille::valeur).sum();
    }

    /** Somme des règlements à terme à venir (négative si les achats l'emportent). */
    public double soldeEngagements() {
        return engagements.stream().mapToDouble(EngagementTerme::montant).sum();
    }

    /** Valeur nette : liquidités, titres et règlements à terme à venir. */
    public double valeurTotale() {
        return liquidites + valeurTitres() + soldeEngagements();
    }

    /** Montant utilisable pour un achat, un retrait ou un virement (découvert compris, achats à terme déduits). */
    public double disponible() {
        return liquidites + decouvertAutorise + Math.min(0, soldeEngagements());
    }
}
