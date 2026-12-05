package bourse.serveur;

/** Client d'une banque : un compte titres protégé par mot de passe (PBKDF2, salé). */
public class Client extends Compte {

    private final String identifiant;

    public Client(String identifiant, String nom, String motDePasse) {
        super(nom);
        this.identifiant = identifiant;
        restaurerAcces(MotDePasse.creer(motDePasse));
    }

    /** Client relu en base : le mot de passe n'est connu que par son empreinte. */
    Client(String identifiant, String nom, MotDePasse.Empreinte acces) {
        super(nom);
        this.identifiant = identifiant;
        restaurerAcces(acces);
    }

    public String getIdentifiant() {
        return identifiant;
    }

    @Override
    public String toString() {
        return identifiant + " (" + getTitulaire() + ")";
    }
}
