package bourse.porteur.strategie;

import bourse.commun.InfoTitre;
import bourse.commun.Sens;
import bourse.commun.TypeTitre;

import java.util.List;

/**
 * Accumulation progressive d'un titre en plusieurs tranches (le cours monte), conservation,
 * puis distribution en tranches (le cours redescend), et on recommence avec un autre titre.
 */
public final class AccumulationDistribution implements Strategie {

    private enum Phase { CHOIX, ACCUMULATION, CONSERVATION, DISTRIBUTION }

    private Phase phase = Phase.CHOIX;
    private String cible;
    private int tranches;
    private int fait;
    private int attente;

    @Override
    public String nom() {
        return "Accumulation / distribution";
    }

    @Override
    public String description() {
        return "Achète un titre en plusieurs tranches, le conserve, puis le revend en tranches.";
    }

    @Override
    public List<Decision> decider(Contexte c) {
        switch (phase) {
            case CHOIX -> {
                List<InfoTitre> candidats = c.titres().stream()
                        .filter(t -> c.alea().nextDouble() < 0.2 || t.type() != TypeTitre.OBLIGATION).toList();
                if (candidats.isEmpty()) {
                    return List.of();
                }
                cible = candidats.get(c.alea().nextInt(candidats.size())).code();
                tranches = 4 + c.alea().nextInt(5);
                fait = 0;
                phase = Phase.ACCUMULATION;
                return decider(c);
            }
            case ACCUMULATION -> {
                if (fait++ >= tranches) {
                    phase = Phase.CONSERVATION;
                    attente = 3 + c.alea().nextInt(5);
                    return List.of();
                }
                long q = c.quantitePour(cible, 0.03 + c.alea().nextDouble() * 0.03);
                return q <= 0 ? List.of() : List.of(new Decision(cible, Sens.ACHAT, q,
                        String.format("accumulation de %s, tranche %d/%d", cible, fait, tranches)));
            }
            case CONSERVATION -> {
                if (--attente <= 0) {
                    phase = Phase.DISTRIBUTION;
                    fait = 0;
                }
                return List.of();
            }
            default -> {
                long detenu = c.quantite(cible);
                if (detenu <= 0) {
                    phase = Phase.CHOIX;
                    return List.of();
                }
                fait++;
                long q = fait >= tranches ? detenu : Math.max(1, detenu / Math.max(1, tranches - fait + 1));
                return List.of(new Decision(cible, Sens.VENTE, q, String.format("distribution de %s", cible)));
            }
        }
    }
}
