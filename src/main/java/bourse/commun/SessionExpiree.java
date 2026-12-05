package bourse.commun;

/** Jeton de session inconnu, fermé ou expiré : le client doit se reconnecter. */
public class SessionExpiree extends BourseException {
    private static final long serialVersionUID = 1L;

    public SessionExpiree(String message) {
        super(message);
    }
}
