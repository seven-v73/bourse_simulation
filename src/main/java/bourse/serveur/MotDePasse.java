package bourse.serveur;

import bourse.commun.BourseException;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Hachage des mots de passe : PBKDF2-HMAC-SHA256 salé, avec un grand nombre
 * d'itérations pour rendre une attaque par dictionnaire coûteuse si la base fuit.
 *
 * <p>Les empreintes des anciennes versions (un simple SHA-256 salé, {@code iterations = 0})
 * restent vérifiables ; elles sont renforcées à la première connexion réussie.</p>
 */
final class MotDePasse {

    /** Itérations PBKDF2 (réglable avec -Dcotalis.pbkdf2.iterations, par exemple pour les tests). */
    static final int ITERATIONS = Integer.getInteger("cotalis.pbkdf2.iterations", 210_000);
    /** Longueur minimale d'un nouveau mot de passe. */
    static final int LONGUEUR_MIN = 6;
    private static final int LONGUEUR_SEL = 16;
    private static final int LONGUEUR_CLE = 32;
    private static final SecureRandom ALEA = new SecureRandom();

    /** Empreinte d'un mot de passe ; {@code iterations == 0} désigne l'ancien format SHA-256. */
    record Empreinte(byte[] sel, byte[] hash, int iterations) {

        Empreinte {
            sel = sel.clone();
            hash = hash.clone();
        }

        @Override
        public byte[] sel() {
            return sel.clone();
        }

        @Override
        public byte[] hash() {
            return hash.clone();
        }

        /** Comparaison en temps constant. */
        boolean verifier(String motDePasse) {
            if (motDePasse == null) {
                return false;
            }
            byte[] calcule = iterations == 0 ? ancienSha256(sel, motDePasse) : pbkdf2(motDePasse, sel, iterations);
            return MessageDigest.isEqual(hash, calcule);
        }

        /** Vrai si l'empreinte est plus faible que le réglage actuel (ancien format, moins d'itérations). */
        boolean aRenforcer() {
            return iterations < ITERATIONS;
        }

        @Override
        public String toString() {
            return "Empreinte[PBKDF2, " + iterations + " itérations]"; // jamais le sel ni le hash dans un journal
        }
    }

    /**
     * Empreinte factice, vérifiée quand l'identifiant n'existe pas : la réponse prend le
     * même temps, ce qui empêche de deviner les identifiants existants au chronomètre.
     */
    static final Empreinte FACTICE = creer("cotalis-factice-" + ALEA.nextLong());

    private MotDePasse() {
    }

    static Empreinte creer(String motDePasse) {
        byte[] sel = new byte[LONGUEUR_SEL];
        ALEA.nextBytes(sel);
        return new Empreinte(sel, pbkdf2(motDePasse, sel, ITERATIONS), ITERATIONS);
    }

    /** Règle appliquée aux mots de passe choisis par les utilisateurs. */
    static void verifierRobustesse(String motDePasse) throws BourseException {
        if (motDePasse == null || motDePasse.length() < LONGUEUR_MIN) {
            throw new BourseException("Le mot de passe doit contenir au moins " + LONGUEUR_MIN + " caractères.");
        }
        if (motDePasse.length() > 200) {
            throw new BourseException("Mot de passe trop long (200 caractères au plus).");
        }
    }

    private static byte[] pbkdf2(String motDePasse, byte[] sel, int iterations) {
        char[] caracteres = motDePasse.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(caracteres, sel, iterations, LONGUEUR_CLE * 8);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 indisponible", e);
        } finally {
            spec.clearPassword();
            Arrays.fill(caracteres, '\0');
        }
    }

    /** Ancien format (versions précédentes) : SHA-256(sel ‖ mot de passe). */
    private static byte[] ancienSha256(byte[] sel, String motDePasse) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(sel);
            return md.digest(motDePasse.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
