package bourse.porteur.strategie;

import bourse.commun.InfoStrategie;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Registre des stratégies de gros porteurs : une ligne par stratégie disponible. */
public final class Strategies {

    private static final Map<String, Supplier<Strategie>> FABRIQUES = new LinkedHashMap<>();

    static {
        enregistrer(AccumulationDistribution::new);
        enregistrer(SuiveurTendance::new);
        enregistrer(Contrarien::new);
        enregistrer(Bruit::new);
    }

    private Strategies() {
    }

    /** Ajoute une stratégie au registre (son nom sert de clé). */
    public static synchronized void enregistrer(Supplier<Strategie> fabrique) {
        FABRIQUES.put(fabrique.get().nom(), fabrique);
    }

    /** Nouvelle instance de la stratégie nommée (chaque gros porteur a la sienne). */
    public static synchronized Strategie creer(String nom) {
        Supplier<Strategie> f = FABRIQUES.get(nom);
        if (f == null) {
            throw new IllegalArgumentException("Stratégie inconnue : " + nom + " (disponibles : " + FABRIQUES.keySet() + ")");
        }
        return f.get();
    }

    public static synchronized List<InfoStrategie> liste() {
        List<InfoStrategie> res = new ArrayList<>();
        for (Supplier<Strategie> f : FABRIQUES.values()) {
            Strategie s = f.get();
            res.add(new InfoStrategie(s.nom(), s.description()));
        }
        return res;
    }
}
