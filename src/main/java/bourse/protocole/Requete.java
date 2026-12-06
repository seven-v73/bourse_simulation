package bourse.protocole;

import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Requête du protocole : un {@link EnTete} suivi d'un corps de paramètres nommés.
 *
 * <pre>
 * ┌─────────────── en-tête ───────────────┐┌──────── corps ────────┐
 * │ version │ type │ n° │ émetteur │ jeton │ horodatage ││ montant=250.0 ...     │
 * └───────────────────────────────────────┘└───────────────────────┘
 * </pre>
 *
 * <p>Le même format circule dans une file entre activités d'une même machine (mode local)
 * et par RMI entre machines ({@code BanqueService.traiter}).</p>
 */
public record Requete(EnTete entete, Map<String, Serializable> corps) implements Serializable {

    public static final int VERSION = 1;
    private static final AtomicLong NUMEROS = new AtomicLong();

    public Requete {
        corps = Collections.unmodifiableMap(new LinkedHashMap<>(corps));
    }

    /** Commence une requête : {@code Requete.de(DEPOT, jeton, "client alice").avec("montant", 250.0).fin()}. */
    public static Constructeur de(TypeRequete type, String jeton, String emetteur) {
        return new Constructeur(type, jeton, emetteur);
    }

    public Serializable get(String nom) {
        return corps.get(nom);
    }

    public String texte(String nom) {
        Serializable v = corps.get(nom);
        return v == null ? null : v.toString();
    }

    public double nombre(String nom) throws ErreurProtocole {
        Serializable v = corps.get(nom);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim().replace(',', '.'));
            } catch (NumberFormatException e) {
                // signalé plus bas
            }
        }
        throw new ErreurProtocole("Paramètre « " + nom + " » : nombre attendu.");
    }

    public long entier(String nom) throws ErreurProtocole {
        Serializable v = corps.get(nom);
        if (v instanceof Long || v instanceof Integer || v instanceof Short) {
            return ((Number) v).longValue();
        }
        if (v instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                // signalé plus bas
            }
        }
        throw new ErreurProtocole("Paramètre « " + nom + " » : nombre entier attendu.");
    }

    public <E extends Enum<E>> E enumere(String nom, Class<E> type) throws ErreurProtocole {
        Serializable v = corps.get(nom);
        if (type.isInstance(v)) {
            return type.cast(v);
        }
        if (v instanceof String s) {
            try {
                return Enum.valueOf(type, s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                // signalé plus bas
            }
        }
        throw new ErreurProtocole("Paramètre « " + nom + " » invalide.");
    }

    /** Paramètre absent ou invalide. */
    public static final class ErreurProtocole extends Exception {
        private static final long serialVersionUID = 1L;

        public ErreurProtocole(String message) {
            super(message);
        }
    }

    public static final class Constructeur {
        private final TypeRequete type;
        private final String jeton;
        private final String emetteur;
        private final Map<String, Serializable> corps = new LinkedHashMap<>();

        private Constructeur(TypeRequete type, String jeton, String emetteur) {
            this.type = type;
            this.jeton = jeton;
            this.emetteur = emetteur;
        }

        public Constructeur avec(String nom, Serializable valeur) {
            if (valeur != null) {
                corps.put(nom, valeur);
            }
            return this;
        }

        public Requete fin() {
            return new Requete(new EnTete(VERSION, type, NUMEROS.incrementAndGet(), emetteur, jeton,
                    System.currentTimeMillis()), corps);
        }
    }
}
