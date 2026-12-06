package bourse.commun;

/**
 * Catégorie d'actif coté. Pour en ajouter une : une constante ici (son libellé), une
 * sous-classe de {@code Titre} côté serveur, et une fabrique enregistrée dans
 * {@code Catalogue.CATEGORIES} ; les titres se déclarent ensuite dans le catalogue.
 */
public enum TypeTitre {
    ACTION("Action"),
    OBLIGATION("Obligation"),
    MATIERE_PREMIERE("Matière première");

    private final String libelle;

    TypeTitre(String libelle) {
        this.libelle = libelle;
    }

    public String libelle() {
        return libelle;
    }
}
