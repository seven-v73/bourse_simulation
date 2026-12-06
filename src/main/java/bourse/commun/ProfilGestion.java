package bourse.commun;

import java.io.Serializable;

/**
 * Gestion différenciée d'un client : autorisation de découvert et virement automatique
 * du portefeuille vers le compte quand les liquidités passent sous un seuil (la banque
 * vend alors des titres du portefeuille source pour remonter au montant cible).
 *
 * @param decouvertAutorise  découvert accordé, en euros (0 : aucun ; plafonné par la banque)
 * @param virementAutomatique vrai pour activer le virement automatique
 * @param seuilBas           seuil de déclenchement : liquidités en dessous de ce montant
 * @param montantCible       liquidités visées après le virement (supérieur au seuil)
 * @param portefeuilleSource portefeuille dont les titres sont vendus
 */
public record ProfilGestion(double decouvertAutorise, boolean virementAutomatique, double seuilBas,
                            double montantCible, String portefeuilleSource) implements Serializable {

    public static ProfilGestion parDefaut() {
        return new ProfilGestion(0, false, 1_000, 5_000, "Principal");
    }
}
