package bourse.espace.entrees;

import bourse.espace.Entree;

/**
 * Présence d'un gestionnaire de banque dans l'espace : les gestionnaires de valeur des
 * titres envoient une demande de mise à jour à chaque banque inscrite.
 */
public class InscriptionBanque implements Entree {
    private static final long serialVersionUID = 1L;

    public String banque;

    public InscriptionBanque() {
    }

    public InscriptionBanque(String banque) {
        this.banque = banque;
    }
}
