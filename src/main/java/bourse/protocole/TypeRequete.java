package bourse.protocole;

/**
 * Opérations du protocole. Chaque opération d'un client sur sa banque est une requête
 * de l'un de ces types ; le corps de la requête porte les paramètres nommés indiqués.
 */
public enum TypeRequete {
    /** identifiant, motDePasse → jeton */
    CONNEXION(false),
    /** identifiant, nom, motDePasse → jeton (ouverture de compte) */
    OUVERTURE(false),
    DECONNEXION(true),
    /** → Consultation (situation et 10 dernières opérations) */
    CONSULTATION(true),
    /** → EtatCompte */
    ETAT(true),
    /** → liste des 10 dernières opérations */
    DERNIERES_OPERATIONS(true),
    /** → historique complet */
    HISTORIQUE(true),
    /** montant */
    DEPOT(true),
    /** montant */
    RETRAIT(true),
    /** banque, identifiant, montant, motif */
    VIREMENT(true),
    /** motDePasse (confirmation) */
    CLOTURE(true),
    /** nom */
    CREER_PORTEFEUILLE(true),
    /** portefeuille, code, quantite → ExecutionOrdre */
    ACHAT(true),
    /** portefeuille, code, quantite → ExecutionOrdre */
    VENTE(true),
    /** portefeuille, code, sens, quantite → EngagementTerme (option à terme, réglée fin de mois) */
    ORDRE_A_TERME(true),
    /** portefeuille, code, sens, quantite, typeOrdre, prix → OrdreEnAttente */
    ORDRE_CONDITIONNEL(true),
    /** id */
    ANNULER_ORDRE(true),
    /** → ProfilGestion */
    PROFIL(true),
    /** profil */
    MODIFIER_PROFIL(true),
    /** → liste de MessageClient */
    MESSAGES(true),
    MESSAGES_LUS(true),
    /** → Evolution */
    EVOLUTION(true),
    /** → Composantes */
    COMPOSANTES(true),
    /** → liste d'InfoTitre */
    COURS(false);

    private final boolean authentifiee;

    TypeRequete(boolean authentifiee) {
        this.authentifiee = authentifiee;
    }

    /** Vrai si la requête exige un jeton de session dans son en-tête. */
    public boolean authentifiee() {
        return authentifiee;
    }
}
