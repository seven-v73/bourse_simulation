package bourse.client;

import bourse.reseau.Reseau;
import bourse.commun.BanqueService;
import bourse.commun.BourseException;
import bourse.commun.EtatCompte;
import bourse.commun.ObservateurCompte;

import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Client bancaire distant : se connecte à une banque via RMI pour consulter et gérer
 * ses portefeuilles.
 *
 * <pre>java bourse.client.ClientBanque [hôte] [port]</pre>
 */
public class ClientBanque {

    private final Scanner entree = new Scanner(System.in);
    private BanqueService banque;
    private String jeton;

    public static void main(String[] args) throws Exception {
        String hote = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;
        new ClientBanque().executer(hote, port);
    }

    private void executer(String hote, int port) throws RemoteException, NotBoundException {
        Registry registre = Reseau.registre(hote, port);
        List<String> banques = new ArrayList<>();
        for (String nom : registre.list()) {
            if (nom.startsWith(BanqueService.PREFIXE_REGISTRE)) {
                banques.add(nom);
            }
        }
        if (banques.isEmpty()) {
            System.out.println("Aucune banque disponible sur " + hote + ":" + port);
            return;
        }
        System.out.println("Banques disponibles :");
        for (int i = 0; i < banques.size(); i++) {
            BanqueService b = (BanqueService) registre.lookup(banques.get(i));
            System.out.printf("  %d. %s%n", i + 1, b.conditions());
        }
        int choix = lireEntier("Votre banque", 1, banques.size());
        banque = (BanqueService) registre.lookup(banques.get(choix - 1));

        while (jeton == null) {
            String id = lire("Identifiant");
            String mdp = lire("Mot de passe");
            try {
                jeton = banque.connecter(id, mdp);
            } catch (BourseException e) {
                System.out.println("  " + e.getMessage());
            }
        }
        System.out.println();
        afficherCompte();

        boolean continuer = true;
        while (continuer) {
            System.out.println("""

                    1. Cours du marché          5. Créer un portefeuille
                    2. Mon compte               6. Déposer / retirer
                    3. Acheter                  7. Historique
                    4. Vendre                   8. Suivi en temps réel
                    0. Quitter""");
            int option = lireEntier("Choix", 0, 8);
            try {
                switch (option) {
                    case 1 -> System.out.print(Affichage.tableauCours(banque.cours()));
                    case 2 -> afficherCompte();
                    case 3 -> System.out.println(Affichage.execution(banque.acheter(jeton,
                            lire("Portefeuille (Entrée = Principal)"), lire("Code du titre").toUpperCase(),
                            lireEntier("Quantité", 1, Integer.MAX_VALUE))));
                    case 4 -> System.out.println(Affichage.execution(banque.vendre(jeton,
                            lire("Portefeuille (Entrée = Principal)"), lire("Code du titre").toUpperCase(),
                            lireEntier("Quantité", 1, Integer.MAX_VALUE))));
                    case 5 -> {
                        banque.creerPortefeuille(jeton, lire("Nom du portefeuille"));
                        System.out.println("Portefeuille créé.");
                    }
                    case 6 -> {
                        double montant = lireMontant("Montant (négatif pour un retrait)");
                        if (montant >= 0) {
                            banque.deposer(jeton, montant);
                        } else {
                            banque.retirer(jeton, -montant);
                        }
                        System.out.println("Opération effectuée.");
                    }
                    case 7 -> System.out.print(Affichage.historique(banque.historique(jeton)));
                    case 8 -> suiviTempsReel();
                    default -> continuer = false;
                }
            } catch (BourseException e) {
                System.out.println("Refusé : " + e.getMessage());
            } catch (RemoteException e) {
                System.out.println("Erreur de communication avec la banque : " + e.getMessage());
            }
        }
        try {
            banque.deconnecter(jeton);
        } catch (RemoteException ignored) {
            // le serveur est peut-être déjà arrêté
        }
        System.exit(0);
    }

    /** Abonnement RMI par rappel : la banque pousse la valorisation à chaque mouvement de cours. */
    private void suiviTempsReel() throws RemoteException, BourseException {
        ObservateurCompte obs = new ObservateurCompte() {
            private double precedent = Double.NaN;

            @Override
            public void compteMisAJour(EtatCompte e) {
                double v = e.valeurTotale();
                String delta = Double.isNaN(precedent) ? "" : Affichage.pourcent((v / precedent - 1) * 100);
                precedent = v;
                System.out.printf("[%tT] Titres %s | Liquidités %s | Total %s %s%n", System.currentTimeMillis(),
                        Affichage.euros(e.valeurTitres()), Affichage.euros(e.liquidites()),
                        Affichage.euros(v), delta);
            }

            @Override
            public void messageRecu(bourse.commun.MessageClient m) {
                System.out.printf("[%tT] Message de la banque — %s : %s%n", System.currentTimeMillis(), m.titre(), m.texte());
            }
        };
        ObservateurCompte souche = Reseau.exporter((ObservateurCompte) obs);
        banque.abonner(jeton, souche);
        System.out.println("Suivi en temps réel — appuyez sur Entrée pour arrêter.");
        entree.nextLine();
        banque.desabonner(jeton, souche);
        UnicastRemoteObject.unexportObject(obs, true);
    }

    // ------------------------------------------------------------------ saisie

    private String lire(String invite) {
        System.out.print(invite + " : ");
        if (!entree.hasNextLine()) {
            System.exit(0);
        }
        return entree.nextLine().trim();
    }

    private int lireEntier(String invite, int min, int max) {
        while (true) {
            try {
                int v = Integer.parseInt(lire(invite));
                if (v >= min && v <= max) {
                    return v;
                }
            } catch (NumberFormatException ignored) {
                // nouvelle saisie
            }
            System.out.printf("  Entrez un nombre entre %d et %d.%n", min, max);
        }
    }

    private double lireMontant(String invite) {
        while (true) {
            try {
                return Double.parseDouble(lire(invite).replace(',', '.'));
            } catch (NumberFormatException e) {
                System.out.println("  Montant invalide.");
            }
        }
    }

    private void afficherCompte() throws RemoteException {
        try {
            System.out.print(Affichage.compte(banque.consulterCompte(jeton)));
        } catch (BourseException e) {
            System.out.println("Refusé : " + e.getMessage());
        }
    }
}
