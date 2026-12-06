package bourse.espace.entrees;

import bourse.espace.Entree;

/** Réponse d'un gestionnaire de banque à l'horloge : le pas est traité pour tous ses clients. */
public class CompteRendu implements Entree {
    private static final long serialVersionUID = 1L;

    public String banque;
    public Long pas;
    /** Titres mis à jour pendant ce pas. */
    public Integer titres;
    /** Clients revalorisés. */
    public Integer clients;
    /** Messages envoyés aux clients (alertes, virements automatiques, règlements...). */
    public Integer messages;

    public CompteRendu() {
    }

    public static CompteRendu gabarit(String banque, long pas) {
        CompteRendu c = new CompteRendu();
        c.banque = banque;
        c.pas = pas;
        return c;
    }

    public CompteRendu(String banque, long pas, int titres, int clients, int messages) {
        this.banque = banque;
        this.pas = pas;
        this.titres = titres;
        this.clients = clients;
        this.messages = messages;
    }
}
