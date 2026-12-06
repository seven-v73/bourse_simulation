package bourse.espace;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Espace de tuples en mémoire, utilisable localement ou exporté par RMI.
 *
 * <ul>
 *   <li>Les entrées sont stockées <b>par copie</b> (sérialisées à l'écriture, recopiées à la
 *       lecture) : un participant local se comporte exactement comme un participant distant,
 *       et ne peut pas modifier une entrée après l'avoir écrite.</li>
 *   <li>Correspondance par gabarit sur les champs publics (voir {@link Entree}), entrées les
 *       plus anciennes d'abord.</li>
 *   <li>Les lectures bloquantes attendent une écriture ou l'expiration du délai ; les baux
 *       expirés sont purgés au fil des accès et chaque seconde.</li>
 *   <li>Les écouteurs sont appelés sur un fil dédié : un écouteur distant lent ou
 *       injoignable ne bloque jamais une écriture (il est retiré s'il ne répond plus).</li>
 * </ul>
 */
public class EspaceTuples extends UnicastRemoteObject implements EspaceService {

    private static final long serialVersionUID = 1L;
    /** Taille maximale d'une entrée sérialisée (protège la mémoire du serveur). */
    private static final int TAILLE_MAX = 256 * 1024;
    /** Nombre maximal d'entrées présentes à la fois. */
    private static final int ENTREES_MAX = 100_000;

    /** Une entrée stockée : sa forme sérialisée, sa classe et ses champs (pour la correspondance). */
    private static final class Stockee {
        final long bail;
        final byte[] octets;
        final Class<?> classe;
        final Entree copie; // copie interne, jamais rendue telle quelle
        volatile long echeance;

        Stockee(long bail, byte[] octets, Entree copie, long echeance) {
            this.bail = bail;
            this.octets = octets;
            this.classe = copie.getClass();
            this.copie = copie;
            this.echeance = echeance;
        }
    }

    private static final class Inscription {
        final long bail;
        final Entree gabarit;
        final EcouteurEspace ecouteur;
        final AtomicLong sequence = new AtomicLong();
        volatile long echeance;

        Inscription(long bail, Entree gabarit, EcouteurEspace ecouteur, long echeance) {
            this.bail = bail;
            this.gabarit = gabarit;
            this.ecouteur = ecouteur;
            this.echeance = echeance;
        }
    }

    private final transient Object verrou = new Object();
    private final transient List<Stockee> entrees = new ArrayList<>();
    private final transient Map<Long, Inscription> inscriptions = new ConcurrentHashMap<>();
    private final transient AtomicLong baux = new AtomicLong();
    private final transient LongSupplier horloge;
    private final transient ExecutorService notifications = Executors.newSingleThreadExecutor(r -> demon(r, "espace-notifications"));
    private final transient ScheduledExecutorService menage = Executors.newSingleThreadScheduledExecutor(r -> demon(r, "espace-menage"));
    private static final Map<Class<?>, Field[]> CHAMPS = new ConcurrentHashMap<>();

    /** Espace exporté sur un port libre. */
    public EspaceTuples() throws RemoteException {
        this(0);
    }

    /** @param portExport port TCP de l'objet distant (0 : port libre) */
    public EspaceTuples(int portExport) throws RemoteException {
        this(portExport, System::currentTimeMillis);
    }

    EspaceTuples(int portExport, LongSupplier horloge) throws RemoteException {
        super(portExport);
        this.horloge = horloge;
        menage.scheduleWithFixedDelay(this::purger, 1, 1, TimeUnit.SECONDS);
    }

    private static Thread demon(Runnable r, String nom) {
        Thread t = new Thread(r, nom);
        t.setDaemon(true);
        return t;
    }

    /** Arrête les fils de l'espace et le retire de RMI. */
    public void arreter() {
        menage.shutdownNow();
        notifications.shutdownNow();
        try {
            UnicastRemoteObject.unexportObject(this, true);
        } catch (java.rmi.NoSuchObjectException ignored) {
            // déjà retiré
        }
    }

    // ------------------------------------------------------------------ opérations

    @Override
    public Bail ecrire(Entree entree, long dureeMs) {
        Objects.requireNonNull(entree, "entrée");
        verifierClasse(entree.getClass());
        byte[] octets = serialiser(entree);
        Entree copie = deserialiser(octets);
        long bail = baux.incrementAndGet();
        long echeance = echeance(dureeMs);
        Stockee s = new Stockee(bail, octets, copie, echeance);
        synchronized (verrou) {
            if (entrees.size() >= ENTREES_MAX) {
                purgerSousVerrou(horloge.getAsLong());
                if (entrees.size() >= ENTREES_MAX) {
                    throw new IllegalStateException("Espace plein (" + ENTREES_MAX + " entrées)");
                }
            }
            entrees.add(s);
            verrou.notifyAll();
        }
        prevenir(s);
        return new Bail(bail, echeance);
    }

    @Override
    public <T extends Entree> T lire(T gabarit, long attenteMs) throws InterruptedException {
        return chercher(gabarit, attenteMs, false);
    }

    @Override
    public <T extends Entree> T prendre(T gabarit, long attenteMs) throws InterruptedException {
        return chercher(gabarit, attenteMs, true);
    }

    @Override
    public <T extends Entree> T lireSiPresent(T gabarit) {
        return chercherSansAttente(gabarit, false);
    }

    @Override
    public <T extends Entree> T prendreSiPresent(T gabarit) {
        return chercherSansAttente(gabarit, true);
    }

    @Override
    public <T extends Entree> List<T> lireTout(T gabarit, int max) {
        return tout(gabarit, max, false);
    }

    @Override
    public <T extends Entree> List<T> prendreTout(T gabarit, int max) {
        return tout(gabarit, max, true);
    }

    @Override
    public Bail notifier(Entree gabarit, EcouteurEspace ecouteur, long dureeMs) {
        Objects.requireNonNull(gabarit, "gabarit");
        Objects.requireNonNull(ecouteur, "écouteur");
        verifierClasse(gabarit.getClass());
        long bail = baux.incrementAndGet();
        long echeance = echeance(dureeMs);
        inscriptions.put(bail, new Inscription(bail, deserialiser(serialiser(gabarit)), ecouteur, echeance));
        return new Bail(bail, echeance);
    }

    @Override
    public boolean renouveler(long bail, long dureeMs) {
        long echeance = echeance(dureeMs);
        long maintenant = horloge.getAsLong();
        Inscription i = inscriptions.get(bail);
        if (i != null && i.echeance > maintenant) {
            i.echeance = echeance;
            return true;
        }
        synchronized (verrou) {
            for (Stockee s : entrees) {
                if (s.bail == bail && s.echeance > maintenant) {
                    s.echeance = echeance;
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean annuler(long bail) {
        if (inscriptions.remove(bail) != null) {
            return true;
        }
        synchronized (verrou) {
            return entrees.removeIf(s -> s.bail == bail);
        }
    }

    @Override
    public Map<String, Integer> contenu() {
        Map<String, Integer> res = new TreeMap<>();
        synchronized (verrou) {
            purgerSousVerrou(horloge.getAsLong());
            for (Stockee s : entrees) {
                res.merge(s.classe.getSimpleName(), 1, Integer::sum);
            }
        }
        return res;
    }

    /** Nombre total d'entrées présentes (pour les tests et le journal). */
    public int taille() {
        synchronized (verrou) {
            purgerSousVerrou(horloge.getAsLong());
            return entrees.size();
        }
    }

    // ------------------------------------------------------------------ mécanique

    private <T extends Entree> T chercher(T gabarit, long attenteMs, boolean retirer) throws InterruptedException {
        Objects.requireNonNull(gabarit, "gabarit");
        long limite = attenteMs <= 0 ? 0 : (attenteMs == POUR_TOUJOURS ? Long.MAX_VALUE
                : saturer(System.nanoTime(), TimeUnit.MILLISECONDS.toNanos(attenteMs)));
        synchronized (verrou) {
            while (true) {
                Stockee s = trouver(gabarit, retirer);
                if (s != null) {
                    return copie(s);
                }
                if (attenteMs <= 0) {
                    return null;
                }
                long resteNs = limite == Long.MAX_VALUE ? Long.MAX_VALUE : limite - System.nanoTime();
                if (resteNs <= 0) {
                    return null;
                }
                long resteMs = resteNs == Long.MAX_VALUE ? 1_000 : Math.max(1, TimeUnit.NANOSECONDS.toMillis(resteNs));
                verrou.wait(Math.min(resteMs, 1_000)); // réveil au moins chaque seconde : baux expirés
            }
        }
    }

    private <T extends Entree> T chercherSansAttente(T gabarit, boolean retirer) {
        Objects.requireNonNull(gabarit, "gabarit");
        synchronized (verrou) {
            Stockee s = trouver(gabarit, retirer);
            return s == null ? null : copie(s);
        }
    }

    private <T extends Entree> List<T> tout(T gabarit, int max, boolean retirer) {
        Objects.requireNonNull(gabarit, "gabarit");
        List<T> res = new ArrayList<>();
        long maintenant = horloge.getAsLong();
        synchronized (verrou) {
            Iterator<Stockee> it = entrees.iterator();
            while (it.hasNext() && res.size() < max) {
                Stockee s = it.next();
                if (s.echeance <= maintenant) {
                    it.remove();
                    continue;
                }
                if (correspond(gabarit, s)) {
                    if (retirer) {
                        it.remove();
                    }
                    res.add(copie(s));
                }
            }
        }
        return res;
    }

    /** Sous le verrou : la plus ancienne entrée vivante qui correspond (retirée si demandé). */
    private Stockee trouver(Entree gabarit, boolean retirer) {
        long maintenant = horloge.getAsLong();
        Iterator<Stockee> it = entrees.iterator();
        while (it.hasNext()) {
            Stockee s = it.next();
            if (s.echeance <= maintenant) {
                it.remove();
                continue;
            }
            if (correspond(gabarit, s)) {
                if (retirer) {
                    it.remove();
                }
                return s;
            }
        }
        return null;
    }

    /** Vrai si l'entrée est de la classe du gabarit (ou d'une sous-classe) et a les mêmes valeurs non nulles. */
    static boolean correspond(Entree gabarit, Entree entree) {
        if (!gabarit.getClass().isAssignableFrom(entree.getClass())) {
            return false;
        }
        try {
            for (Field f : champs(gabarit.getClass())) {
                Object attendu = f.get(gabarit);
                if (attendu != null && !attendu.equals(f.get(entree))) {
                    return false;
                }
            }
            return true;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean correspond(Entree gabarit, Stockee s) {
        return gabarit.getClass().isAssignableFrom(s.classe) && correspond(gabarit, s.copie);
    }

    /** Champs pris en compte par la correspondance : publics, non statiques, non transitoires, non finals. */
    static Field[] champs(Class<?> classe) {
        return CHAMPS.computeIfAbsent(classe, c -> {
            List<Field> res = new ArrayList<>();
            for (Field f : c.getFields()) {
                int m = f.getModifiers();
                if (!Modifier.isStatic(m) && !Modifier.isTransient(m) && !Modifier.isFinal(m)) {
                    res.add(f);
                }
            }
            return res.toArray(new Field[0]);
        });
    }

    /** Applique les règles des entrées JavaSpaces : pas de champ public de type primitif. */
    private static void verifierClasse(Class<?> classe) {
        for (Field f : champs(classe)) {
            if (f.getType().isPrimitive()) {
                throw new IllegalArgumentException("Champ " + classe.getSimpleName() + "." + f.getName()
                        + " de type primitif : utilisez le type enveloppe (une entrée doit accepter null).");
            }
        }
    }

    private void prevenir(Stockee s) {
        if (inscriptions.isEmpty()) {
            return;
        }
        long maintenant = horloge.getAsLong();
        for (Inscription i : inscriptions.values()) {
            if (i.echeance <= maintenant) {
                inscriptions.remove(i.bail);
                continue;
            }
            if (correspond(i.gabarit, s)) {
                long sequence = i.sequence.incrementAndGet();
                Entree copie = deserialiser(s.octets);
                try {
                    notifications.execute(() -> {
                        try {
                            i.ecouteur.entreeEcrite(i.bail, sequence, copie);
                        } catch (RemoteException | RuntimeException e) {
                            inscriptions.remove(i.bail); // écouteur injoignable ou en erreur
                        }
                    });
                } catch (java.util.concurrent.RejectedExecutionException arrete) {
                    return;
                }
            }
        }
    }

    private void purger() {
        long maintenant = horloge.getAsLong();
        inscriptions.values().removeIf(i -> i.echeance <= maintenant);
        synchronized (verrou) {
            purgerSousVerrou(maintenant);
            verrou.notifyAll();
        }
    }

    private void purgerSousVerrou(long maintenant) {
        entrees.removeIf(s -> s.echeance <= maintenant);
    }

    private long echeance(long dureeMs) {
        if (dureeMs <= 0) {
            throw new IllegalArgumentException("Durée de bail positive attendue.");
        }
        return dureeMs == POUR_TOUJOURS ? Long.MAX_VALUE : saturer(horloge.getAsLong(), dureeMs);
    }

    private static long saturer(long a, long b) {
        long r = a + b;
        return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Entree> T copie(Stockee s) {
        return (T) deserialiser(s.octets);
    }

    private static byte[] serialiser(Entree e) {
        ByteArrayOutputStream tampon = new ByteArrayOutputStream(256);
        try (ObjectOutputStream out = new ObjectOutputStream(tampon)) {
            out.writeObject(e);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Entrée non sérialisable : " + ex.getMessage(), ex);
        }
        if (tampon.size() > TAILLE_MAX) {
            throw new IllegalArgumentException("Entrée trop volumineuse (" + tampon.size() + " octets)");
        }
        return tampon.toByteArray();
    }

    private static Entree deserialiser(byte[] octets) {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(octets))) {
            return (Entree) in.readObject();
        } catch (IOException | ClassNotFoundException ex) {
            throw new IllegalStateException("Entrée illisible : " + ex.getMessage(), ex);
        }
    }

    /** Description courte du contenu, pour les journaux. */
    @Override
    public String toString() {
        Map<String, Integer> c = new LinkedHashMap<>(contenu());
        return "EspaceTuples" + c;
    }
}
