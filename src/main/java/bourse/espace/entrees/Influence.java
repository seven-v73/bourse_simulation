package bourse.espace.entrees;

import bourse.commun.Sens;
import bourse.espace.Entree;

/**
 * Trace de l'action d'un gros porteur sur un titre, publiée dans l'espace : les
 * gestionnaires de banque la lisent pour attribuer les mouvements de cours et prévenir
 * leurs clients concernés.
 */
public class Influence implements Entree {
    private static final long serialVersionUID = 1L;

    /** Pas de cotation pendant lequel l'ordre a été exécuté. */
    public Long pas;
    public String porteur;
    public String code;
    public Sens sens;
    public Long quantite;
    public Double coursAvant;
    public Double coursApres;
    public Long instant;

    public Influence() {
    }

    public static Influence duPas(long pas) {
        Influence i = new Influence();
        i.pas = pas;
        return i;
    }

    public Influence(long pas, String porteur, String code, Sens sens, long quantite, double coursAvant,
                     double coursApres, long instant) {
        this.pas = pas;
        this.porteur = porteur;
        this.code = code;
        this.sens = sens;
        this.quantite = quantite;
        this.coursAvant = coursAvant;
        this.coursApres = coursApres;
        this.instant = instant;
    }
}
