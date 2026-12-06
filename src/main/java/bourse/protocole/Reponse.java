package bourse.protocole;

import bourse.commun.BourseException;
import bourse.commun.EnregistrementEnAttente;
import bourse.commun.SessionExpiree;

import java.io.Serializable;

/** Réponse du protocole : un en-tête (statut) et un contenu (null si refus). */
public record Reponse(EnTeteReponse entete, Serializable contenu) implements Serializable {

    public boolean ok() {
        return entete.statut() == Statut.OK;
    }

    /**
     * Contenu d'une réponse réussie ; sinon lève l'exception correspondant au statut, pour
     * que les appels typés ({@code banque.deposer(...)}) se comportent comme avant.
     */
    @SuppressWarnings("unchecked")
    public <T> T contenuOuErreur() throws BourseException {
        return switch (entete.statut()) {
            case OK -> (T) contenu;
            case SESSION_EXPIREE -> throw new SessionExpiree(entete.message());
            case NON_ENREGISTREE -> throw new EnregistrementEnAttente(entete.message());
            case REFUS, ERREUR -> throw new BourseException(entete.message());
        };
    }
}
