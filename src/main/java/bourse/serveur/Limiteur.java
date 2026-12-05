package bourse.serveur;

import bourse.commun.BourseException;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Freine les essais de mots de passe : après {@code seuil} échecs pour une même clé
 * (un identifiant, une adresse IP...), la clé est bloquée un moment, de plus en plus
 * longtemps si les échecs continuent. Une réussite remet le compteur à zéro.
 */
final class Limiteur {

    private static final class Etat {
        int echecs;
        long premierEchec;
        long bloqueJusqua;
        int niveau;
    }

    private final int seuil;
    private final long fenetreMs;
    private final long blocageInitialMs;
    private final long blocageMaxMs;
    private final LongSupplier horloge;
    private final Map<String, Etat> etats = new ConcurrentHashMap<>();

    /** Réglage des connexions : 5 échecs en 15 min, puis blocage de 30 s, doublé à chaque récidive (15 min au plus). */
    static Limiteur connexions() {
        return new Limiteur(5, Duration.ofMinutes(15), Duration.ofSeconds(30), Duration.ofMinutes(15),
                System::currentTimeMillis);
    }

    Limiteur(int seuil, Duration fenetre, Duration blocageInitial, Duration blocageMax, LongSupplier horloge) {
        this.seuil = seuil;
        this.fenetreMs = fenetre.toMillis();
        this.blocageInitialMs = blocageInitial.toMillis();
        this.blocageMaxMs = blocageMax.toMillis();
        this.horloge = horloge;
    }

    /** Refuse la tentative si la clé est bloquée. */
    void verifier(String cle) throws BourseException {
        Etat e = etats.get(cle);
        if (e == null) {
            return;
        }
        long reste;
        synchronized (e) {
            reste = e.bloqueJusqua - horloge.getAsLong();
        }
        if (reste > 0) {
            throw new BourseException("Trop de tentatives : réessayez dans " + duree(reste) + ".");
        }
    }

    void echec(String cle) {
        long maintenant = horloge.getAsLong();
        if (etats.size() > 50_000) {
            etats.entrySet().removeIf(x -> maintenant - x.getValue().premierEchec > fenetreMs
                    && x.getValue().bloqueJusqua < maintenant);
        }
        Etat e = etats.computeIfAbsent(cle, k -> new Etat());
        synchronized (e) {
            if (e.echecs > 0 && maintenant - e.premierEchec > fenetreMs) {
                e.echecs = 0; // fenêtre écoulée : on repart de zéro
                if (e.bloqueJusqua < maintenant) {
                    e.niveau = 0;
                }
            }
            if (e.echecs == 0) {
                e.premierEchec = maintenant;
            }
            e.echecs++;
            if (e.echecs >= seuil) {
                long blocage = Math.min(blocageMaxMs, blocageInitialMs << Math.min(e.niveau, 20));
                e.bloqueJusqua = maintenant + blocage;
                e.niveau++;
                e.echecs = 0;
            }
        }
    }

    void succes(String cle) {
        etats.remove(cle);
    }

    private static String duree(long ms) {
        long s = (ms + 999) / 1000;
        return s < 60 ? s + " s" : ((s + 59) / 60) + " min";
    }
}
