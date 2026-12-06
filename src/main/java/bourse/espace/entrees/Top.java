package bourse.espace.entrees;

import bourse.espace.Entree;

/**
 * Top de l'horloge du marché : un nouveau jour de bourse simulé commence. Les
 * gestionnaires de valeur des titres l'attendent pour calculer leur nouvelle valeur.
 */
public class Top implements Entree {
    private static final long serialVersionUID = 1L;

    /** Numéro du pas de cotation (un pas = un jour de bourse simulé). */
    public Long pas;
    /** Instant réel du top (millisecondes depuis l'époque). */
    public Long instant;

    public Top() {
    }

    public Top(Long pas) {
        this.pas = pas;
    }

    public Top(long pas, long instant) {
        this.pas = pas;
        this.instant = instant;
    }
}
