package bourse.commun;

import java.io.Serializable;
import java.util.List;

/**
 * Situation complète d'un client (ou d'un gros porteur) : liquidités, portefeuilles et
 * ordres conditionnels en attente. Les montants sont exacts au centime.
 */
public record EtatCompte(String titulaire, String etablissement, double liquidites,
                         List<EtatPortefeuille> portefeuilles, List<OrdreEnAttente> ordres) implements Serializable {

    public double valeurTitres() {
        return portefeuilles.stream().mapToDouble(EtatPortefeuille::valeur).sum();
    }

    public double valeurTotale() {
        return liquidites + valeurTitres();
    }
}
