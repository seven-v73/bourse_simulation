package bourse.commun;

/** Nature d'un message envoyé par la banque à son client. */
public enum NatureMessage {
    /** Compte débiteur depuis N jours : à régulariser, sous peine de clôture. */
    ALERTE_DECOUVERT("Compte débiteur"),
    /** Liquidités au-dessus du seuil sans aucune opération depuis M jours. */
    ALERTE_INACTIVITE("Liquidités inactives"),
    /** Vente de titres faite par le virement automatique du portefeuille vers le compte. */
    VIREMENT_AUTOMATIQUE("Virement automatique"),
    /** Virement reçu d'un autre client. */
    VIREMENT_RECU("Virement reçu"),
    /** Règlement en fin de mois d'un ordre à terme. */
    REGLEMENT_TERME("Règlement à terme"),
    /** Mouvement d'un titre détenu provoqué par un gros porteur. */
    GROS_PORTEUR("Gros porteur"),
    /** Ordre conditionnel exécuté ou annulé par la banque. */
    ORDRE("Ordre"),
    /** Clôture du compte. */
    CLOTURE("Clôture"),
    INFORMATION("Information");

    private final String libelle;

    NatureMessage(String libelle) {
        this.libelle = libelle;
    }

    public String libelle() {
        return libelle;
    }
}
