package bourse.espace.entrees;

import bourse.commun.Sens;
import bourse.espace.Entree;

/** Ordre massif déposé par un gros porteur ; l'exécuteur du marché le prend et l'exécute. */
public class OrdreBloc implements Entree {
    private static final long serialVersionUID = 1L;

    /** Identifiant unique de la demande, repris dans le {@link ResultatOrdre}. */
    public String demande;
    public String porteur;
    /** Jeton de session du gros porteur : l'exécuteur refuse un ordre sans session valide. */
    public String jeton;
    public String code;
    public Sens sens;
    public Long quantite;

    public OrdreBloc() {
    }

    public OrdreBloc(String demande, String porteur, String jeton, String code, Sens sens, long quantite) {
        this.demande = demande;
        this.porteur = porteur;
        this.jeton = jeton;
        this.code = code;
        this.sens = sens;
        this.quantite = quantite;
    }
}
