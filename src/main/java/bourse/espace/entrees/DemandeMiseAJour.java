package bourse.espace.entrees;

import bourse.espace.Entree;

/**
 * Requête d'un gestionnaire de valeur (une activité par titre) auprès d'un gestionnaire
 * de banque : nouvelle valeur de référence du titre sur le marché international, calculée
 * par sa fonction paramétrique pour le pas donné.
 */
public class DemandeMiseAJour implements Entree {
    private static final long serialVersionUID = 1L;

    /** Banque destinataire. */
    public String banque;
    public String code;
    public Long pas;
    /** Valeur de référence : valeur fondamentale (action, matière première) ou rendement exigé (obligation). */
    public Double reference;
    /** Fonction paramétrique qui l'a produite, pour le journal. */
    public String fonction;

    public DemandeMiseAJour() {
    }

    /** Gabarit : demandes d'une banque pour un pas. */
    public static DemandeMiseAJour pour(String banque, long pas) {
        DemandeMiseAJour d = new DemandeMiseAJour();
        d.banque = banque;
        d.pas = pas;
        return d;
    }

    public DemandeMiseAJour(String banque, String code, long pas, double reference, String fonction) {
        this.banque = banque;
        this.code = code;
        this.pas = pas;
        this.reference = reference;
        this.fonction = fonction;
    }
}
