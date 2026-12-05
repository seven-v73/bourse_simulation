package bourse.commun;

import java.io.Serializable;
import java.util.List;

/** Situation complète d'un client (ou d'un gros porteur) : liquidités + portefeuilles. */
public record EtatCompte(String titulaire, String etablissement, double liquidites,
                         List<EtatPortefeuille> portefeuilles) implements Serializable {

    public double valeurTitres() {
        return portefeuilles.stream().mapToDouble(EtatPortefeuille::valeur).sum();
    }

    public double valeurTotale() {
        return liquidites + valeurTitres();
    }
}
