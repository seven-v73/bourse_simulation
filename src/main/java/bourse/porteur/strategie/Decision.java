package bourse.porteur.strategie;

import bourse.commun.Sens;

/** Ordre massif qu'une stratégie décide de passer, avec sa raison (pour le journal). */
public record Decision(String code, Sens sens, long quantite, String motif) {
}
