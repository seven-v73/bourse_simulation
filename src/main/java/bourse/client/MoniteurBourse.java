package bourse.client;

import bourse.reseau.Reseau;
import bourse.commun.BourseService;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCours;

import java.util.List;

/**
 * Tableau des cours en temps réel, alimenté par rappel RMI depuis le marché.
 *
 * <pre>java bourse.client.MoniteurBourse [hôte] [port]</pre>
 */
public class MoniteurBourse implements ObservateurCours {

    private static final String EFFACER = "\u001B[H\u001B[2J";

    public static void main(String[] args) throws Exception {
        String hote = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;

        BourseService bourse = (BourseService) Reseau.registre(hote, port).lookup(BourseService.NOM_REGISTRE);
        MoniteurBourse moniteur = new MoniteurBourse();
        ObservateurCours souche = Reseau.exporter((ObservateurCours) moniteur);
        bourse.abonner(souche);
        moniteur.coursMisAJour(bourse.listerTitres());

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                bourse.desabonner(souche);
            } catch (Exception ignored) {
                // serveur arrêté
            }
        }));
        Thread.currentThread().join();
    }

    @Override
    public synchronized void coursMisAJour(List<InfoTitre> titres) {
        System.out.print(EFFACER);
        System.out.printf("=== Tableau des cours — %tT ===%n%n", System.currentTimeMillis());
        System.out.print(Affichage.tableauCours(titres));
        System.out.println("\nCtrl+C pour quitter.");
    }
}
