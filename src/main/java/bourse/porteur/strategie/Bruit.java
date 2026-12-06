package bourse.porteur.strategie;

import bourse.commun.InfoTitre;
import bourse.commun.Sens;

import java.util.List;

/** Teneur de marché bruyant : de temps en temps, un bloc acheté ou vendu au hasard. */
public final class Bruit implements Strategie {

    @Override
    public String nom() {
        return "Aléatoire";
    }

    @Override
    public String description() {
        return "Passe de temps en temps un ordre de bloc au hasard, à l'achat ou à la vente.";
    }

    @Override
    public List<Decision> decider(Contexte c) {
        if (c.titres().isEmpty() || c.alea().nextDouble() > 0.3) {
            return List.of();
        }
        InfoTitre t = c.titres().get(c.alea().nextInt(c.titres().size()));
        long detenu = c.quantite(t.code());
        if (detenu > 0 && c.alea().nextBoolean()) {
            long q = Math.max(1, (long) (detenu * (0.3 + c.alea().nextDouble() * 0.7)));
            return List.of(new Decision(t.code(), Sens.VENTE, q, "vente au hasard de " + t.code()));
        }
        long q = c.quantitePour(t.code(), 0.01 + c.alea().nextDouble() * 0.03);
        return q <= 0 ? List.of() : List.of(new Decision(t.code(), Sens.ACHAT, q, "achat au hasard de " + t.code()));
    }
}
