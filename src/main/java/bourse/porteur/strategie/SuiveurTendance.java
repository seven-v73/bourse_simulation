package bourse.porteur.strategie;

import bourse.commun.InfoTitre;
import bourse.commun.Sens;

import java.util.Comparator;
import java.util.List;

/**
 * Suiveur de tendance (momentum) : achète le titre qui a le plus monté sur les derniers
 * pas, et le revend dès que la tendance se retourne. Il amplifie les mouvements.
 */
public final class SuiveurTendance implements Strategie {

    private String detenu;
    private int tours;

    @Override
    public String nom() {
        return "Suiveur de tendance";
    }

    @Override
    public String description() {
        return "Achète le titre le plus en hausse et le revend quand la tendance se retourne.";
    }

    @Override
    public List<Decision> decider(Contexte c) {
        if (detenu != null) {
            tours++;
            long q = c.quantite(detenu);
            if (q <= 0) {
                detenu = null;
                return List.of();
            }
            double t = c.tendance(detenu, 5);
            if (t < 0 || tours > 25) {
                String code = detenu;
                detenu = null;
                return List.of(new Decision(code, Sens.VENTE, q,
                        String.format("tendance de %s retournée (%+.2f %%)", code, t)));
            }
            return List.of();
        }
        InfoTitre meilleur = c.titres().stream()
                .max(Comparator.comparingDouble(x -> c.tendance(x.code(), 10))).orElse(null);
        if (meilleur == null || c.tendance(meilleur.code(), 10) < 0.5) {
            return List.of();
        }
        long q = c.quantitePour(meilleur.code(), 0.08);
        if (q <= 0) {
            return List.of();
        }
        detenu = meilleur.code();
        tours = 0;
        return List.of(new Decision(detenu, Sens.ACHAT, q,
                String.format("%s en hausse de %+.2f %% sur 10 pas", detenu, c.tendance(detenu, 10))));
    }
}
