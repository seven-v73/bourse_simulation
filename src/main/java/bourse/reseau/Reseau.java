package bourse.reseau;

import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.ExportException;
import java.rmi.server.UnicastRemoteObject;
import java.util.Collections;
import java.util.Locale;

/**
 * Accès au réseau local : choix de l'adresse à annoncer, préparation des rappels RMI
 * et ports utilisés par l'application.
 *
 * <p>RMI inscrit dans chaque souche l'adresse de la machine qui exporte l'objet. Si
 * cette adresse est {@code localhost} ou celle d'une interface virtuelle (Docker…),
 * les autres appareils ne peuvent pas joindre l'objet. Le serveur annonce donc son
 * adresse sur le réseau local, et chaque poste client annonce l'adresse de
 * l'interface par laquelle il voit le serveur, pour recevoir les rappels.
 */
public final class Reseau {

    /** Registre RMI et objets du serveur. */
    public static final int PORT_RMI = 1099;
    /** Objets de rappel exportés par les postes clients (observateurs). */
    public static final int PORT_RAPPELS = 1100;
    /** Interface web (téléphones, tablettes, navigateurs). */
    public static final int PORT_WEB = 8080;
    /** Découverte automatique des serveurs (UDP). */
    public static final int PORT_DECOUVERTE = 4446;

    private static final String PROPRIETE_HOTE = "java.rmi.server.hostname";

    /**
     * Classes acceptées à la désérialisation (appels et réponses RMI) : le contrat de
     * l'application, les types de base du JDK et la mécanique RMI. Tout le reste est
     * refusé, ainsi que les flux anormalement gros ou profonds : un appareil malveillant
     * du réseau ne peut pas faire instancier une classe arbitraire présente sur le
     * classpath (attaque par « gadget » de désérialisation).
     */
    static final String FILTRE = String.join(";",
            "maxdepth=20", "maxrefs=100000", "maxbytes=10000000", "maxarray=1000000",
            "bourse.commun.**", "bourse.espace.**", "bourse.protocole.*",
            "java.lang.*", "java.lang.reflect.Proxy", "java.util.*", "java.time.*", "java.rmi.**", "java.net.InetAddress",
            "java.net.Inet4Address", "java.net.Inet6Address", "java.net.InetAddress$*",
            "sun.rmi.**", "jdk.proxy*", "com.sun.proxy.*",
            "!*");

    private Reseau() {
    }

    /**
     * Installe le filtre de désérialisation pour tout le processus (une seule fois).
     * À appeler au démarrage, avant tout échange RMI.
     */
    public static synchronized void filtrerDeserialisation() {
        if (java.io.ObjectInputFilter.Config.getSerialFilter() != null) {
            return; // déjà installé (ou imposé par -Djdk.serialFilter)
        }
        try {
            java.io.ObjectInputFilter.Config.setSerialFilter(java.io.ObjectInputFilter.Config.createFilter(FILTRE));
        } catch (IllegalStateException deja) {
            // un filtre a été installé entre-temps
        }
    }

    /**
     * Meilleure adresse IPv4 de cette machine sur le réseau local : une interface
     * active, ni boucle locale ni interface virtuelle, de préférence Wi-Fi ou Ethernet.
     * Renvoie {@code localhost} si la machine n'est connectée à aucun réseau.
     */
    public static String adresseLocale() {
        String meilleure = null;
        int meilleurScore = -1;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()
                        || virtuelle(ni.getName(), ni.getDisplayName())) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) {
                        continue;
                    }
                    int score = (a.isSiteLocalAddress() ? 2 : 0) + (physique(ni.getName(), ni.getDisplayName()) ? 1 : 0);
                    if (score > meilleurScore) {
                        meilleurScore = score;
                        meilleure = a.getHostAddress();
                    }
                }
            }
        } catch (SocketException ignored) {
            // pas d'accès aux interfaces : repli ci-dessous
        }
        return meilleure != null ? meilleure : "localhost";
    }

    /**
     * Interface virtuelle (conteneurs, machines virtuelles, VPN) à écarter. Sous Windows,
     * Java nomme toutes les cartes {@code eth0}, {@code wlan1}... : seul le nom affiché
     * (« Hyper-V Virtual Ethernet Adapter », « vEthernet (WSL) »...) les distingue.
     */
    static boolean virtuelle(String nom, String nomAffiche) {
        String n = nom.toLowerCase(Locale.ROOT);
        if (n.startsWith("docker") || n.startsWith("br-") || n.startsWith("veth") || n.startsWith("virbr")
                || n.startsWith("vmnet") || n.startsWith("vboxnet") || n.startsWith("tun") || n.startsWith("tap")
                || n.startsWith("wg") || n.startsWith("zt") || n.startsWith("tailscale") || n.startsWith("lxc")
                || n.startsWith("podman") || n.startsWith("cni")) {
            return true;
        }
        String d = nomAffiche == null ? "" : nomAffiche.toLowerCase(Locale.ROOT);
        for (String motif : new String[]{"virtual", "vethernet", "hyper-v", "vmware", "virtualbox", "wsl",
                "tap-windows", "tap-", "wireguard", "tailscale", "zerotier", "openvpn", "wintun", "npcap",
                "loopback", "bluetooth", "teredo", "isatap", "pseudo"}) {
            if (d.contains(motif)) {
                return true;
            }
        }
        return false;
    }

    static boolean physique(String nom, String nomAffiche) {
        String n = nom.toLowerCase(Locale.ROOT);
        String d = nomAffiche == null ? "" : nomAffiche.toLowerCase(Locale.ROOT);
        return n.startsWith("wl") || n.startsWith("eth") || n.startsWith("en") || n.startsWith("wi")
                || d.contains("wi-fi") || d.contains("wireless") || d.contains("ethernet");
    }

    /** Vrai si l'hôte désigne cette machine (boucle locale ou l'une de ses adresses). */
    public static boolean estLocale(String hote) {
        try {
            InetAddress a = InetAddress.getByName(hote);
            return a.isLoopbackAddress() || a.isAnyLocalAddress() || NetworkInterface.getByInetAddress(a) != null;
        } catch (UnknownHostException | SocketException e) {
            return false;
        }
    }

    /**
     * Adresse de l'interface locale par laquelle on joint {@code hote}. Aucun paquet
     * n'est envoyé : le système choisit seulement la route.
     */
    public static String adresseVers(String hote) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(new InetSocketAddress(InetAddress.getByName(hote), PORT_RMI));
            InetAddress locale = s.getLocalAddress();
            if (locale != null && !locale.isAnyLocalAddress()) {
                return locale.getHostAddress();
            }
        } catch (Exception ignored) {
            // hôte introuvable : repli ci-dessous
        }
        return adresseLocale();
    }

    /**
     * À appeler avant de contacter un serveur : fixe l'adresse que ce poste annonce
     * dans ses objets de rappel, si elle ne l'est pas déjà (par exemple parce que
     * cette JVM héberge aussi le serveur).
     */
    public static void preparerClient(String hote) {
        filtrerDeserialisation();
        if (System.getProperty(PROPRIETE_HOTE) == null) {
            System.setProperty(PROPRIETE_HOTE, estLocale(hote) ? "localhost" : adresseVers(hote));
        }
    }

    /** Registre RMI du serveur, après préparation des rappels. */
    public static Registry registre(String hote, int port) throws RemoteException {
        preparerClient(hote);
        return LocateRegistry.getRegistry(hote, port);
    }

    /**
     * Exporte un objet de rappel sur le port fixe {@link #PORT_RAPPELS} (une seule
     * règle de pare-feu suffit), ou sur un port libre si ce port est déjà pris par une
     * autre application.
     */
    @SuppressWarnings("unchecked")
    public static <T extends Remote> T exporter(T objet) throws RemoteException {
        try {
            return (T) UnicastRemoteObject.exportObject(objet, PORT_RAPPELS);
        } catch (ExportException e) {
            return (T) UnicastRemoteObject.exportObject(objet, 0);
        }
    }
}
