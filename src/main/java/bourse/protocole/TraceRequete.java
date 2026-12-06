package bourse.protocole;

import java.io.Serializable;

/** Requête traitée par une banque, telle que l'administration la voit dans le journal. */
public record TraceRequete(String banque, EnTete entete, Statut statut, String message, long dureeMicros)
        implements Serializable {
}
