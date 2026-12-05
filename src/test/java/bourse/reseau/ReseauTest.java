package bourse.reseau;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Réseau local : adresse annoncée et découverte des serveurs")
class ReseauTest {

    @Test
    @DisplayName("L'adresse annoncée n'est jamais une boucle locale tant qu'un réseau existe")
    void adresseLocale() {
        String a = Reseau.adresseLocale();
        assertFalse(a.startsWith("127."), a);
        assertTrue(Reseau.estLocale(a), "l'adresse choisie doit appartenir à cette machine");
        assertTrue(Reseau.estLocale("localhost"));
    }

    @Test
    @DisplayName("Un poste trouve le serveur par diffusion UDP, avec ses ports RMI et web")
    void decouverte() {
        Decouverte.repondre("10.9.8.7", 4321, 8765);
        List<Decouverte.Serveur> trouves = Decouverte.chercher(1500);
        assertTrue(trouves.stream().anyMatch(s -> s.hote().equals("10.9.8.7") && s.portRmi() == 4321 && s.portWeb() == 8765),
                "serveur annoncé introuvable : " + trouves);
    }

    @Test
    @DisplayName("Le filtre de désérialisation accepte le contrat RMI et refuse toute autre classe")
    void filtreDeserialisation() throws Exception {
        java.io.ObjectInputFilter filtre = java.io.ObjectInputFilter.Config.createFilter(Reseau.FILTRE);
        bourse.commun.EtatCompte etat = new bourse.commun.EtatCompte("A", "B", 1.5, List.of(), List.of());
        assertEquals(etat, relire(etat, filtre));
        java.io.InvalidClassException refus = org.junit.jupiter.api.Assertions.assertThrows(java.io.InvalidClassException.class,
                () -> relire(new java.util.ArrayList<>(List.of(new java.awt.Point(1, 2))), filtre));
        assertTrue(refus.getMessage().contains("REJECTED"), refus.getMessage());
        org.junit.jupiter.api.Assertions.assertThrows(java.io.InvalidClassException.class,
                () -> relire(new javax.swing.DefaultListModel<String>(), filtre));
    }

    private static Object relire(Object o, java.io.ObjectInputFilter filtre) throws Exception {
        java.io.ByteArrayOutputStream octets = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(octets)) {
            out.writeObject(o);
        }
        try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(octets.toByteArray()))) {
            in.setObjectInputFilter(filtre);
            return in.readObject();
        }
    }

    @Test
    @DisplayName("Interfaces virtuelles écartées, y compris sous Windows où seul le nom affiché les distingue")
    void interfacesVirtuelles() {
        // Linux
        assertTrue(Reseau.virtuelle("docker0", "docker0"));
        assertTrue(Reseau.virtuelle("veth1a2b", "veth1a2b"));
        assertFalse(Reseau.virtuelle("wlp2s0", "wlp2s0"));
        // Windows : Java nomme toutes les cartes ethN / wlanN
        assertTrue(Reseau.virtuelle("eth5", "Hyper-V Virtual Ethernet Adapter"));
        assertTrue(Reseau.virtuelle("eth6", "vEthernet (WSL)"));
        assertTrue(Reseau.virtuelle("eth2", "VirtualBox Host-Only Ethernet Adapter"));
        assertTrue(Reseau.virtuelle("eth3", "VMware Virtual Ethernet Adapter for VMnet8"));
        assertTrue(Reseau.virtuelle("wlan3", "Microsoft Wi-Fi Direct Virtual Adapter"));
        assertTrue(Reseau.virtuelle("net4", "Bluetooth Device (Personal Area Network)"));
        assertFalse(Reseau.virtuelle("wlan1", "Intel(R) Wi-Fi 6 AX201 160MHz"));
        assertFalse(Reseau.virtuelle("eth1", "Realtek PCIe GbE Family Controller"));
        assertTrue(Reseau.physique("wlan1", "Intel(R) Wi-Fi 6 AX201 160MHz"));
        assertTrue(Reseau.physique("net7", "Qualcomm Atheros Wireless Network Adapter"));
    }
}
