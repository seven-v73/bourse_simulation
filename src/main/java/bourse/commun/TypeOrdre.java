package bourse.commun;

/** Type d'un ordre conditionnel, conservé par la banque jusqu'à son déclenchement. */
public enum TypeOrdre {
    /**
     * À cours limité : un achat ne s'exécute qu'à un prix inférieur ou égal à la limite,
     * une vente qu'à un prix supérieur ou égal.
     */
    LIMITE("Limite"),
    /**
     * À seuil de déclenchement : dès que le cours franchit le seuil (à la hausse pour un
     * achat, à la baisse pour une vente « stop-loss »), l'ordre part au marché.
     */
    STOP("Stop");

    private final String libelle;

    TypeOrdre(String libelle) {
        this.libelle = libelle;
    }

    public String libelle() {
        return libelle;
    }
}
