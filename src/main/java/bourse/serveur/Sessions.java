package bourse.serveur;

import bourse.commun.SessionExpiree;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * Jetons de session : 256 bits aléatoires, expirés après une période d'inactivité et,
 * en tout état de cause, après une durée maximale. Chaque utilisation valide prolonge
 * la session ; un flux en direct ouvert (rappel RMI ou flux web) compte comme une utilisation.
 *
 * @param <T> ce que désigne le jeton (client, compte de gros porteur)
 */
final class Sessions<T> {

    /** Réglages par défaut : 30 min d'inactivité, 24 h au plus. */
    static final Duration INACTIVITE = Duration.ofMinutes(Long.getLong("cotalis.session.inactiviteMinutes", 30));
    static final Duration DUREE_MAX = Duration.ofHours(24);

    private static final SecureRandom ALEA = new SecureRandom();

    private static final class Session<T> {
        final T valeur;
        final long ouverte;
        volatile long vue;

        Session(T valeur, long maintenant) {
            this.valeur = valeur;
            this.ouverte = maintenant;
            this.vue = maintenant;
        }
    }

    private final Map<String, Session<T>> sessions = new ConcurrentHashMap<>();
    private final long inactiviteMs;
    private final long dureeMaxMs;
    private final LongSupplier horloge;
    private final AtomicInteger appels = new AtomicInteger();

    Sessions() {
        this(INACTIVITE, DUREE_MAX, System::currentTimeMillis);
    }

    Sessions(Duration inactivite, Duration dureeMax, LongSupplier horloge) {
        this.inactiviteMs = inactivite.toMillis();
        this.dureeMaxMs = dureeMax.toMillis();
        this.horloge = horloge;
    }

    String ouvrir(T valeur) {
        byte[] octets = new byte[32];
        ALEA.nextBytes(octets);
        String jeton = Base64.getUrlEncoder().withoutPadding().encodeToString(octets);
        sessions.put(jeton, new Session<>(valeur, horloge.getAsLong()));
        purgerDeTempsEnTemps();
        return jeton;
    }

    /** Valide le jeton et prolonge la session. */
    T valider(String jeton) throws SessionExpiree {
        T t = toucher(jeton);
        if (t == null) {
            throw new SessionExpiree("Session expirée ou invalide : reconnectez-vous.");
        }
        return t;
    }

    /** Prolonge la session si elle est encore valide ; null sinon. */
    T toucher(String jeton) {
        Session<T> s = vivante(jeton);
        if (s == null) {
            return null;
        }
        s.vue = horloge.getAsLong();
        return s.valeur;
    }

    /** Lecture sans prolonger la session (null si inconnue ou expirée). */
    T consulter(String jeton) {
        Session<T> s = vivante(jeton);
        return s == null ? null : s.valeur;
    }

    void fermer(String jeton) {
        if (jeton != null) {
            sessions.remove(jeton);
        }
    }

    /** Ferme toutes les sessions qui désignent cette valeur (compte clôturé). */
    void fermerTout(T valeur) {
        sessions.values().removeIf(s -> s.valeur == valeur);
    }

    int taille() {
        return sessions.size();
    }

    private Session<T> vivante(String jeton) {
        if (jeton == null) {
            return null;
        }
        purgerDeTempsEnTemps();
        Session<T> s = sessions.get(jeton);
        if (s != null && expiree(s, horloge.getAsLong())) {
            sessions.remove(jeton, s);
            return null;
        }
        return s;
    }

    private boolean expiree(Session<T> s, long maintenant) {
        return maintenant - s.vue > inactiviteMs || maintenant - s.ouverte > dureeMaxMs;
    }

    private void purgerDeTempsEnTemps() {
        if (appels.incrementAndGet() % 256 == 0) {
            long maintenant = horloge.getAsLong();
            sessions.values().removeIf(s -> expiree(s, maintenant));
        }
    }
}
