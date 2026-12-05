package bourse.commun;

import java.io.Serializable;
import java.util.List;

/** Contenu valorisé d'un portefeuille de titres. */
public record EtatPortefeuille(String nom, List<PositionInfo> positions) implements Serializable {

    public double valeur() {
        return positions.stream().mapToDouble(PositionInfo::valeur).sum();
    }

    public double plusValue() {
        return positions.stream().mapToDouble(PositionInfo::plusValue).sum();
    }
}
