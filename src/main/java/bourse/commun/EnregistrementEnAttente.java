package bourse.commun;

/**
 * L'opération a été appliquée, mais la base de données n'a pas pu l'enregistrer (ou pas
 * encore) : elle n'est pas confirmée. Le serveur la réécrit automatiquement dès que la
 * base répond de nouveau.
 */
public class EnregistrementEnAttente extends BourseException {
    private static final long serialVersionUID = 1L;

    public EnregistrementEnAttente(String message) {
        super(message);
    }
}
