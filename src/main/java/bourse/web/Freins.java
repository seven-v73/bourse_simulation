package bourse.web;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Freine les essais de mots de passe venant d'une même adresse IP sur l'interface web
 * (connexion administrateur). Même principe que le limiteur du serveur : après
 * {@code seuil} échecs dans la fenêtre, l'adresse est bloquée un moment, de plus en plus
 * longtemps si les échecs continuent ; une réussite remet le compteur à zéro.
 *
 * <p>Nécessaire car, vu du serveur, toutes les requêtes web viennent de la même
 * adresse (« local ») : sans ce frein, un appareil du réseau pourrait essayer des
 * mots de passe sans être distingué des autres.
 */
final class Freins {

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

    /** 5 échecs en 15 min, puis 30 s de blocage, doublé à chaque récidive (15 min au plus). */
    Freins() {
        this(5, 15 * 60_000L, 30_000L, 15 * 60_000L, System::currentTimeMillis);
    }

    Freins(int seuil, long fenetreMs, long blocageInitialMs, long blocageMaxMs, LongSupplier horloge) {
        this.seuil = seuil;
        this.fenetreMs = fenetreMs;
        this.blocageInitialMs = blocageInitialMs;
        this.blocageMaxMs = blocageMaxMs;
        this.horloge = horloge;
    }

    /** Temps de blocage restant pour cette adresse, en millisecondes (0 : essai permis). */
    long resteBlocage(String cle) {
        Etat e = etats.get(cle);
        if (e == null) {
            return 0;
        }
        synchronized (e) {
            return Math.max(0, e.bloqueJusqua - horloge.getAsLong());
        }
    }

    void echec(String cle) {
        long maintenant = horloge.getAsLong();
        if (etats.size() > 10_000) {
            etats.entrySet().removeIf(x -> maintenant - x.getValue().premierEchec > fenetreMs
                    && x.getValue().bloqueJusqua < maintenant);
        }
        Etat e = etats.computeIfAbsent(cle, k -> new Etat());
        synchronized (e) {
            if (e.echecs > 0 && maintenant - e.premierEchec > fenetreMs) {
                e.echecs = 0;
                if (e.bloqueJusqua < maintenant) {
                    e.niveau = 0;
                }
            }
            if (e.echecs == 0) {
                e.premierEchec = maintenant;
            }
            e.echecs++;
            if (e.echecs >= seuil) {
                e.bloqueJusqua = maintenant + Math.min(blocageMaxMs, blocageInitialMs << Math.min(e.niveau, 20));
                e.niveau++;
                e.echecs = 0;
            }
        }
    }

    void succes(String cle) {
        etats.remove(cle);
    }

    static String duree(long ms) {
        long s = (ms + 999) / 1000;
        return s < 60 ? s + " s" : ((s + 59) / 60) + " min";
    }
}
