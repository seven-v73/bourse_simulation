package bourse.serveur;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Catalogue des titres cotés, lu dans un fichier texte : il suffit d'y ajouter une ligne
 * pour coter un nouveau titre, sans toucher au code.
 *
 * <pre>
 * # catégorie ; code ; libellé ; paramètres (nom=valeur) ; fonction=...
 * action      ; NEXA ; Nexa Technologies ; cours=132.40 ; volatilite=0.006 ; liquidite=150000 ; fonction=aleatoire(0.0002, 0.003)
 * obligation  ; ET10 ; Emprunt d'État 10 ans ; nominal=1000 ; coupon=0.0275 ; maturite=10 ; taux=0.030 ; liquidite=40000
 * matiere     ; OR   ; Or ; cours=2350 ; volatilite=0.004 ; liquidite=30000 ; unite=once ; fonction=cycle(0.03, 120, 0.0001, 0.002)
 * </pre>
 *
 * <p>Le fichier {@code catalogue.txt} du dossier des données remplace, s'il existe, le
 * catalogue fourni avec l'application. Une nouvelle catégorie d'actif s'enregistre dans
 * {@link #CATEGORIES} avec la fabrique qui crée ses titres.</p>
 */
public final class Catalogue {

    /** Crée un titre d'une catégorie à partir des paramètres d'une ligne du catalogue. */
    @FunctionalInterface
    public interface Fabrique {
        Titre creer(String code, String libelle, Parametres p);
    }

    /** Catégories connues : nom utilisé dans le catalogue → fabrique. */
    public static final Map<String, Fabrique> CATEGORIES = new LinkedHashMap<>();

    static {
        CATEGORIES.put("action", (code, libelle, p) -> new Action(code, libelle, p.nombre("cours"),
                p.nombre("volatilite"), p.entier("liquidite")));
        CATEGORIES.put("obligation", (code, libelle, p) -> new Obligation(code, libelle, p.nombre("nominal"),
                p.nombre("coupon"), (int) p.entier("maturite"), p.nombre("taux"), p.entier("liquidite")));
        CATEGORIES.put("matiere", (code, libelle, p) -> new MatierePremiere(code, libelle, p.nombre("cours"),
                p.nombre("volatilite"), p.entier("liquidite"), p.texte("unite", "unité")));
    }

    private Catalogue() {
    }

    /** Paramètres nommés d'une ligne du catalogue. */
    public static final class Parametres {
        private final Map<String, String> valeurs;
        private final String ligne;

        Parametres(Map<String, String> valeurs, String ligne) {
            this.valeurs = valeurs;
            this.ligne = ligne;
        }

        public double nombre(String nom) {
            String v = valeurs.get(nom);
            if (v == null) {
                throw new IllegalArgumentException("paramètre « " + nom + " » manquant : " + ligne);
            }
            return Double.parseDouble(v);
        }

        public long entier(String nom) {
            return Math.round(nombre(nom));
        }

        public String texte(String nom, String parDefaut) {
            return valeurs.getOrDefault(nom, parDefaut);
        }
    }

    /** Catalogue du dossier des données s'il existe, sinon celui de l'application. */
    public static List<Titre> charger(Path dossierDonnees) throws IOException {
        Path local = dossierDonnees == null ? null : dossierDonnees.resolve("catalogue.txt");
        if (local != null && Files.isRegularFile(local)) {
            System.out.println("[Marché] Catalogue des titres : " + local);
            return lire(Files.newInputStream(local));
        }
        InputStream in = Catalogue.class.getResourceAsStream("catalogue.txt");
        if (in == null) {
            throw new IOException("catalogue.txt introuvable dans l'application");
        }
        return lire(in);
    }

    static List<Titre> lire(InputStream in) throws IOException {
        List<Titre> titres = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String ligne;
            int numero = 0;
            while ((ligne = r.readLine()) != null) {
                numero++;
                String l = ligne.strip();
                if (l.isEmpty() || l.startsWith("#")) {
                    continue;
                }
                try {
                    titres.add(titre(l));
                } catch (RuntimeException e) {
                    throw new IOException("catalogue, ligne " + numero + " : " + e.getMessage(), e);
                }
            }
        }
        return titres;
    }

    /** Une ligne : « catégorie ; code ; libellé ; nom=valeur ; ... ». */
    static Titre titre(String ligne) {
        String[] champs = ligne.split(";");
        if (champs.length < 3) {
            throw new IllegalArgumentException("au moins catégorie ; code ; libellé");
        }
        String categorie = champs[0].strip().toLowerCase(Locale.ROOT);
        String code = champs[1].strip().toUpperCase(Locale.ROOT);
        String libelle = champs[2].strip();
        if (!code.matches("[A-Z0-9]{2,12}")) {
            throw new IllegalArgumentException("code invalide : " + code);
        }
        Map<String, String> valeurs = new LinkedHashMap<>();
        for (int i = 3; i < champs.length; i++) {
            String c = champs[i].strip();
            int egal = c.indexOf('=');
            if (egal > 0) {
                valeurs.put(c.substring(0, egal).strip().toLowerCase(Locale.ROOT), c.substring(egal + 1).strip());
            }
        }
        Fabrique f = CATEGORIES.get(categorie);
        if (f == null) {
            throw new IllegalArgumentException("catégorie inconnue : " + categorie + " (connues : " + CATEGORIES.keySet() + ")");
        }
        Titre t = f.creer(code, libelle, new Parametres(valeurs, ligne));
        String fonction = valeurs.get("fonction");
        if (fonction != null) {
            t.utiliserFonction(Fonctions.lire(fonction));
        }
        return t;
    }
}
