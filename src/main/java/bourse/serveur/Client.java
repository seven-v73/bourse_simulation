package bourse.serveur;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/** Client d'une banque : un compte titres protégé par mot de passe (haché et salé). */
public class Client extends Compte {

    private final String identifiant;
    private final byte[] sel;
    private final byte[] empreinte;

    public Client(String identifiant, String nom, String motDePasse) {
        super(nom);
        this.identifiant = identifiant;
        this.sel = new byte[16];
        new SecureRandom().nextBytes(sel);
        this.empreinte = hacher(motDePasse);
    }

    /** Client relu en base : le mot de passe n'est connu que par son sel et son empreinte. */
    Client(String identifiant, String nom, byte[] sel, byte[] empreinte) {
        super(nom);
        this.identifiant = identifiant;
        this.sel = sel.clone();
        this.empreinte = empreinte.clone();
    }

    byte[] sel() {
        return sel.clone();
    }

    byte[] empreinte() {
        return empreinte.clone();
    }

    public String getIdentifiant() {
        return identifiant;
    }

    boolean verifierMotDePasse(String motDePasse) {
        return motDePasse != null && MessageDigest.isEqual(empreinte, hacher(motDePasse));
    }

    private byte[] hacher(String motDePasse) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(sel);
            return md.digest(motDePasse.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String toString() {
        return identifiant + " (" + getTitulaire() + ")";
    }
}
