package bourse.reseau;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Découverte des serveurs Cotalis sur le réseau local, par diffusion UDP : un poste
 * envoie une demande à tout le réseau, chaque serveur répond avec son adresse et
 * ses ports. Ainsi, aucun poste n'a besoin de connaître l'IP du serveur.
 */
public final class Decouverte {

    /** Un serveur trouvé sur le réseau. */
    public record Serveur(String hote, int portRmi, int portWeb, String machine) {

        public String adresseWeb() {
            return "http://" + hote + ":" + portWeb;
        }
    }

    private static final String DEMANDE = "COTALIS?";
    private static final String REPONSE = "COTALIS!";

    private Decouverte() {
    }

    /**
     * Côté serveur : répond aux demandes de découverte, sur un fil démon.
     *
     * @return faux si le port de découverte est déjà pris (autre serveur sur la machine)
     */
    public static boolean repondre(String hote, int portRmi, int portWeb) {
        DatagramSocket socket;
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(Reseau.PORT_DECOUVERTE));
        } catch (SocketException e) {
            return false;
        }
        String machine = nomMachine();
        byte[] reponse = String.join(";", REPONSE, hote, String.valueOf(portRmi), String.valueOf(portWeb), machine)
                .getBytes(StandardCharsets.UTF_8);
        Thread t = new Thread(() -> {
            byte[] tampon = new byte[256];
            while (!socket.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(tampon, tampon.length);
                    socket.receive(p);
                    String m = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    if (m.startsWith(DEMANDE)) {
                        socket.send(new DatagramPacket(reponse, reponse.length, p.getSocketAddress()));
                    }
                } catch (IOException e) {
                    // paquet perdu ou mal formé : on continue d'écouter
                }
            }
        }, "decouverte");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /**
     * Côté poste : cherche les serveurs pendant {@code delaiMs} millisecondes.
     * La demande part vers l'adresse de diffusion de chaque interface (et la boucle
     * locale, pour un serveur sur la même machine).
     */
    public static List<Serveur> chercher(int delaiMs) {
        Map<String, Serveur> trouves = new LinkedHashMap<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            byte[] demande = DEMANDE.getBytes(StandardCharsets.UTF_8);
            for (InetAddress cible : cibles()) {
                try {
                    socket.send(new DatagramPacket(demande, demande.length, cible, Reseau.PORT_DECOUVERTE));
                } catch (IOException ignored) {
                    // interface sans route : on essaie les autres
                }
            }
            long fin = System.currentTimeMillis() + delaiMs;
            byte[] tampon = new byte[256];
            while (true) {
                long reste = fin - System.currentTimeMillis();
                if (reste <= 0) {
                    break;
                }
                socket.setSoTimeout((int) reste);
                DatagramPacket p = new DatagramPacket(tampon, tampon.length);
                try {
                    socket.receive(p);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String[] champs = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split(";");
                if (champs.length >= 5 && champs[0].equals(REPONSE)) {
                    try {
                        Serveur s = new Serveur(champs[1], Integer.parseInt(champs[2]), Integer.parseInt(champs[3]), champs[4]);
                        trouves.putIfAbsent(s.hote() + ":" + s.portRmi(), s);
                    } catch (NumberFormatException ignored) {
                        // réponse d'une autre version : ignorée
                    }
                }
            }
        } catch (IOException ignored) {
            // pas de réseau : aucun serveur
        }
        return new ArrayList<>(trouves.values());
    }

    private static Set<InetAddress> cibles() throws SocketException {
        Set<InetAddress> cibles = new LinkedHashSet<>();
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp()) {
                continue;
            }
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                if (ia.getAddress() instanceof Inet4Address && ia.getBroadcast() != null) {
                    cibles.add(ia.getBroadcast());
                }
            }
        }
        try {
            cibles.add(InetAddress.getByName("255.255.255.255"));
            cibles.add(InetAddress.getLoopbackAddress());
        } catch (IOException ignored) {
            // impossible pour des adresses littérales
        }
        return cibles;
    }

    private static String nomMachine() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "serveur";
        }
    }
}
