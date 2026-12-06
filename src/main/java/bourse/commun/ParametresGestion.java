package bourse.commun;

import java.io.Serializable;

/**
 * Règles de gestion appliquées par toutes les banques, en jours de bourse simulés.
 *
 * @param joursDecouvertMax N : un compte débiteur depuis N jours reçoit une alerte et peut
 *                          être fermé par l'administrateur
 * @param joursInactivite   M : alerte si les liquidités dépassent le seuil sans opération depuis M jours
 * @param seuilInactivite   seuil de liquidités de cette alerte, en euros
 */
public record ParametresGestion(int joursDecouvertMax, int joursInactivite, double seuilInactivite)
        implements Serializable {

    public static ParametresGestion parDefaut() {
        return new ParametresGestion(10, 15, 50_000);
    }
}
