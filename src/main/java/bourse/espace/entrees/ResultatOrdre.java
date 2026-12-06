package bourse.espace.entrees;

import bourse.espace.Entree;

/** Résultat d'un {@link OrdreBloc}, déposé par l'exécuteur du marché pour le gros porteur. */
public class ResultatOrdre implements Entree {
    private static final long serialVersionUID = 1L;

    public String demande;
    public Boolean execute;
    /** Motif du refus, ou compte-rendu. */
    public String message;
    public Double prix;
    public Double coursAvant;
    public Double coursApres;

    public ResultatOrdre() {
    }

    public ResultatOrdre(String demande) {
        this.demande = demande;
    }
}
