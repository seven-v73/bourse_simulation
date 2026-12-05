package bourse.commun;

import java.io.Serializable;

/** Une ligne de portefeuille valorisée au cours actuel. */
public record PositionInfo(String code, String libelle, TypeTitre type, long quantite,
                           double prixRevient, double coursActuel) implements Serializable {

    public double valeur() {
        return quantite * coursActuel;
    }

    public double plusValue() {
        return quantite * (coursActuel - prixRevient);
    }

    public double plusValuePourcent() {
        return prixRevient == 0 ? 0 : (coursActuel / prixRevient - 1) * 100;
    }
}
