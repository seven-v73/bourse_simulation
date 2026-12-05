package bourse.commun;

import java.io.Serializable;

/** Compte-rendu d'exécution d'un ordre. */
public record ExecutionOrdre(String code, Sens sens, long quantite, double prixUnitaire,
                             double frais, double coursAvant, double coursApres) implements Serializable {

    /** Montant brut (hors frais). */
    public double montantBrut() {
        return quantite * prixUnitaire;
    }

    /** Montant net débité (achat) ou crédité (vente). */
    public double montantNet() {
        return sens == Sens.ACHAT ? montantBrut() + frais : montantBrut() - frais;
    }

    /** Impact de l'ordre sur le cours, en %. */
    public double impactPourcent() {
        return (coursApres / coursAvant - 1) * 100;
    }
}
