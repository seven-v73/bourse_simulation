package bourse.commun;

/** Sens d'un ordre de bourse. */
public enum Sens {
    ACHAT(+1),
    VENTE(-1);

    private final int signe;

    Sens(int signe) {
        this.signe = signe;
    }

    /** +1 pour un achat (pression à la hausse), -1 pour une vente. */
    public int signe() {
        return signe;
    }
}
