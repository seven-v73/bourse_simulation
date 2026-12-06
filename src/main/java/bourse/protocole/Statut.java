package bourse.protocole;

/** Statut porté par l'en-tête d'une réponse. */
public enum Statut {
    /** Opération faite et enregistrée. */
    OK,
    /** Refus métier (solde insuffisant, titre inconnu...) ou paramètre invalide. */
    REFUS,
    /** Jeton inconnu ou expiré : se reconnecter. */
    SESSION_EXPIREE,
    /** Opération appliquée mais pas encore enregistrée en base. */
    NON_ENREGISTREE,
    /** Erreur interne du serveur. */
    ERREUR
}
