package bourse.porteur.strategie;

import bourse.commun.InfoTitre;
import bourse.commun.Sens;

import java.util.Comparator;
import java.util.List;

/**
 * Contrarien : achète le titre qui a le plus baissé depuis l'ouverture et le revend une
 * fois remonté. Il amortit les mouvements.
 */
public final class Contrarien implements Strategie {

    private String detenu;
    private double variationAchat;
    private int tours;

    @Override
    public String nom() {
        return "Contrarien";
    }

    @Override
    public String description() {
        return "Achète le titre le plus en baisse depuis l'ouverture et le revend après un rebond.";
    }

    @Override
    public List<Decision> decider(Contexte c) {
        if (detenu != null) {
            tours++;
            long q = c.quantite(detenu);
            InfoTitre t = c.titre(detenu);
            if (q <= 0 || t == null) {
                detenu = null;
                return List.of();
            }
            if (Double.isNaN(variationAchat)) {
                variationAchat = t.variation(); // référence prise après l'impact de notre propre achat
                return List.of();
            }
            if ((tours > 3 && t.variation() > variationAchat + 1.5) || tours > 30) {
                String code = detenu;
                detenu = null;
                return List.of(new Decision(code, Sens.VENTE, q, String.format("rebond de %s pris", code)));
            }
            return List.of();
        }
        InfoTitre pire = c.titres().stream().min(Comparator.comparingDouble(InfoTitre::variation)).orElse(null);
        if (pire == null || pire.variation() > -1.5) {
            return List.of();
        }
        long q = c.quantitePour(pire.code(), 0.08);
        if (q <= 0) {
            return List.of();
        }
        detenu = pire.code();
        variationAchat = Double.NaN;
        tours = 0;
        return List.of(new Decision(detenu, Sens.ACHAT, q,
                String.format("%s en baisse de %.2f %% : achat à contre-courant", detenu, pire.variation())));
    }
}
