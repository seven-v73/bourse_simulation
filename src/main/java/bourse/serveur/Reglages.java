package bourse.serveur;

import bourse.commun.BourseException;
import bourse.commun.ParametresGestion;

/**
 * Règles de gestion partagées par toutes les banques (N, M et seuil des alertes),
 * modifiables par l'administrateur et enregistrées en base.
 */
public final class Reglages {

    private volatile ParametresGestion parametres = ParametresGestion.parDefaut();
    private volatile Persistance persistance;

    public ParametresGestion parametres() {
        return parametres;
    }

    void utiliser(Persistance p) {
        persistance = p;
    }

    /** Valeurs relues en base, sans réécriture. */
    void restaurer(ParametresGestion p) {
        parametres = p;
    }

    public void modifier(ParametresGestion p) throws BourseException {
        if (p == null || p.joursDecouvertMax() < 1 || p.joursDecouvertMax() > 10_000
                || p.joursInactivite() < 1 || p.joursInactivite() > 10_000
                || !Double.isFinite(p.seuilInactivite()) || p.seuilInactivite() < 0 || p.seuilInactivite() > 1e9) {
            throw new BourseException("Règles invalides : N et M entre 1 et 10 000 jours, seuil positif.");
        }
        parametres = p;
        Persistance base = persistance;
        if (base != null) {
            base.parametresModifies(p);
        }
    }
}
