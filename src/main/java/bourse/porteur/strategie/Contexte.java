package bourse.porteur.strategie;

import bourse.commun.EtatCompte;
import bourse.commun.InfoTitre;
import bourse.commun.PositionInfo;

import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Situation présentée à une stratégie à chaque tour.
 *
 * @param titres      cours actuels
 * @param historiques derniers cours de chaque titre, par code
 * @param compte      compte du gros porteur (liquidités, positions)
 */
public record Contexte(List<InfoTitre> titres, Map<String, double[]> historiques, EtatCompte compte, Random alea) {

    public long quantite(String code) {
        return compte.portefeuilles().stream().flatMap(p -> p.positions().stream())
                .filter(p -> p.code().equals(code)).mapToLong(PositionInfo::quantite).sum();
    }

    public InfoTitre titre(String code) {
        return titres.stream().filter(t -> t.code().equals(code)).findFirst().orElse(null);
    }

    /** Rendement sur les {@code n} derniers points de l'historique, en % (0 si trop court). */
    public double tendance(String code, int n) {
        double[] h = historiques.get(code);
        if (h == null || h.length < n + 1) {
            return 0;
        }
        double debut = h[h.length - 1 - n];
        return debut == 0 ? 0 : (h[h.length - 1] / debut - 1) * 100;
    }

    /** Quantité achetable avec une fraction des liquidités, au cours actuel. */
    public long quantitePour(String code, double fractionLiquidites) {
        InfoTitre t = titre(code);
        if (t == null || t.cours() <= 0) {
            return 0;
        }
        return (long) (compte.liquidites() * fractionLiquidites / t.cours());
    }
}
