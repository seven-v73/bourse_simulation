package bourse.commun;

/** Erreur métier (solde insuffisant, titre inconnu, session invalide...). */
public class BourseException extends Exception {
    private static final long serialVersionUID = 1L;

    public BourseException(String message) {
        super(message);
    }
}
