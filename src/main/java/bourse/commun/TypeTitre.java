package bourse.commun;

/** Nature d'un titre coté. */
public enum TypeTitre {
    ACTION("Action"),
    OBLIGATION("Obligation");

    private final String libelle;

    TypeTitre(String libelle) {
        this.libelle = libelle;
    }

    public String libelle() {
        return libelle;
    }
}
