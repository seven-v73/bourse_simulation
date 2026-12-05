package bourse.serveur;

import bourse.commun.EtatPortefeuille;
import bourse.commun.PositionInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Portefeuille de titres. Non synchronisé : l'appelant verrouille le compte propriétaire. */
public class Portefeuille {

    /** Quantité détenue et prix de revient moyen (frais inclus) d'un titre. */
    static final class Position {
        long quantite;
        double prixRevient;
    }

    private final String nom;
    private final Map<String, Position> positions = new LinkedHashMap<>();

    public Portefeuille(String nom) {
        this.nom = nom;
    }

    public String getNom() {
        return nom;
    }

    public long quantite(String code) {
        Position p = positions.get(code);
        return p == null ? 0 : p.quantite;
    }

    public Map<String, Long> quantites() {
        Map<String, Long> res = new LinkedHashMap<>();
        positions.forEach((code, p) -> res.put(code, p.quantite));
        return res;
    }

    /** Vue des positions, pour la persistance (lecture seule, sous le verrou du compte). */
    Map<String, Position> positions() {
        return java.util.Collections.unmodifiableMap(positions);
    }

    /** Position relue en base. */
    void restaurer(String code, long quantite, double prixRevient) {
        Position p = positions.computeIfAbsent(code, c -> new Position());
        p.quantite = quantite;
        p.prixRevient = prixRevient;
    }

    /** Ajoute des titres en recalculant le prix de revient moyen pondéré. */
    void ajouter(String code, long quantite, double coutUnitaire) {
        Position p = positions.computeIfAbsent(code, c -> new Position());
        p.prixRevient = (p.prixRevient * p.quantite + coutUnitaire * quantite) / (p.quantite + quantite);
        p.quantite += quantite;
    }

    void retirer(String code, long quantite) {
        Position p = positions.get(code);
        p.quantite -= quantite;
        if (p.quantite == 0) {
            positions.remove(code);
        }
    }

    EtatPortefeuille etat(Marche marche) {
        List<PositionInfo> lignes = new ArrayList<>();
        positions.forEach((code, p) -> {
            Titre t = marche.titre(code);
            lignes.add(new PositionInfo(code, t.getLibelle(), t.type(), p.quantite, p.prixRevient, t.getCours()));
        });
        return new EtatPortefeuille(nom, lignes);
    }
}
