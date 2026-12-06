package bourse.commun;

import java.io.Serializable;

/**
 * Ligne de la liste des comptes de l'administration.
 *
 * @param joursDebiteur    jours de bourse depuis lesquels le solde est négatif (-1 : créditeur)
 * @param joursInactivite  jours de bourse depuis la dernière opération
 * @param fermable         vrai si le compte est débiteur depuis au moins N jours
 * @param clos             vrai pour un compte clôturé
 * @param cloture          date de clôture et motif (null pour un compte ouvert)
 */
public record ResumeCompte(String banque, String identifiant, String titulaire, double liquidites,
                           double valeurTotale, double decouvertAutorise, int positions, int engagements,
                           long joursDebiteur, long joursInactivite, boolean fermable, boolean clos,
                           String cloture) implements Serializable {
}
