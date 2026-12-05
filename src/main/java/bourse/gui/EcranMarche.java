package bourse.gui;

import bourse.commun.BourseService;
import bourse.commun.InfoTitre;
import bourse.commun.ObservateurCours;
import bourse.reseau.Reseau;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridLayout;
import java.rmi.NoSuchObjectException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Salle de marché : carte des titres (tuiles teintées selon la variation) et graphique
 * détaillé, alimentés par rappel RMI depuis le marché. La connexion s'établit à la
 * première visite et suit le serveur choisi à l'accueil.
 */
final class EcranMarche extends Ecran {

    private final CardLayout etats = new CardLayout();
    private final JPanel corps = Ui.transparent(etats);
    private final EtatVide attente;
    private final HistoriqueCours historique = new HistoriqueCours();
    private final JPanel grille = Ui.transparent(new GridLayout(2, 5, 14, 14));
    private final Map<String, TuileTitre> tuiles = new LinkedHashMap<>();
    private final GraphiqueCours graphique = new GraphiqueCours(historique);
    private final PastilleStatut direct = new PastilleStatut();
    private final JLabel heure = Ui.discret(" ", 12.5f);
    private String resume = "Cotations en direct";
    private BourseService bourse;
    private String serveur;
    private volatile ObservateurCours souche;
    private final ObservateurCours observateur = new ObservateurCours() {
        @Override
        public void coursMisAJour(List<InfoTitre> titres) {
            SwingUtilities.invokeLater(() -> appliquer(titres));
        }
    };

    EcranMarche() {
        attente = new EtatVide("graphique", this::connecter, () -> app.aller("accueil"));
        JPanel vue = Ui.transparent(new BorderLayout(0, 16));
        vue.add(grille, BorderLayout.NORTH);
        vue.add(graphique, BorderLayout.CENTER);
        corps.add(attente, "attente");
        corps.add(vue, "marche");
        add(corps, BorderLayout.CENTER);
        direct.setEtat("Connexion…", Theme::texteDiscret, false);
        majEntete();
    }

    private void majEntete() {
        entete("Salle de marché", resume, heure, direct);
    }

    @Override
    void afficher(String sousPage) {
        if (bourse == null || !(app.hote() + ":" + app.port()).equals(serveur)) {
            connecter();
        }
    }

    private void connecter() {
        String h = app.hote();
        int p = app.port();
        desabonner();
        attente.chargement("Connexion au marché " + h + ":" + p + "…");
        etats.show(corps, "attente");
        direct.setEtat("Connexion…", Theme::texteDiscret, false);
        Ui.enFond(this, () -> {
            BourseService b = (BourseService) Reseau.registre(h, p).lookup(BourseService.NOM_REGISTRE);
            souche = Reseau.exporter(observateur);
            b.abonner(souche);
            return new Object[]{b, b.historiques(), b.listerTitres()};
        }, r -> {
            bourse = (BourseService) r[0];
            serveur = h + ":" + p;
            @SuppressWarnings("unchecked")
            Map<String, double[]> hist = (Map<String, double[]>) r[1];
            historique.charger(hist);
            @SuppressWarnings("unchecked")
            List<InfoTitre> l = (List<InfoTitre>) r[2];
            appliquer(l);
            etats.show(corps, "marche");
            direct.setEtat("En direct", Theme::hausse, true);
        }, ex -> {
            direct.setEtat("Hors ligne", Theme::baisse, false);
            attente.erreur("Marché injoignable", "Impossible de joindre " + h + ":" + p + ". "
                    + "Démarrez le serveur depuis l'accueil, ou rejoignez un serveur du réseau avec « Rechercher ».");
        });
    }

    private void appliquer(List<InfoTitre> titres) {
        historique.ajouter(titres);
        if (tuiles.isEmpty()) {
            for (InfoTitre t : titres) {
                TuileTitre tuile = new TuileTitre(t.code(), historique, this::selectionner);
                tuiles.put(t.code(), tuile);
                grille.add(tuile);
            }
            grille.revalidate();
            if (!titres.isEmpty()) {
                selectionner(titres.get(0).code());
            }
        }
        int hausses = 0;
        int baisses = 0;
        for (InfoTitre t : titres) {
            TuileTitre tuile = tuiles.get(t.code());
            if (tuile != null) {
                tuile.mettreAJour(t);
            }
            if (t.variation() > 0) {
                hausses++;
            } else if (t.variation() < 0) {
                baisses++;
            }
        }
        resume = titres.size() + " titres cotés  ·  " + hausses + " en hausse  ·  " + baisses + " en baisse";
        heure.setText("Mis à jour à " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        majEntete();
        graphique.rafraichir();
    }

    private void selectionner(String code) {
        tuiles.values().forEach(t -> t.setSelectionnee(t.code().equals(code)));
        graphique.selectionner(code);
    }

    private void desabonner() {
        BourseService b = bourse;
        ObservateurCours s = souche;
        bourse = null;
        souche = null;
        if (s == null) {
            return;
        }
        try {
            // Tout de suite : l'observateur pourra être réexporté pour un autre serveur.
            UnicastRemoteObject.unexportObject(observateur, true);
        } catch (NoSuchObjectException ignored) {
            // déjà retiré
        }
        new Thread(() -> {
            try {
                if (b != null) {
                    b.desabonner(s);
                }
            } catch (Exception ignored) {
                // serveur déjà arrêté : il oubliera seul cet observateur
            }
        }).start();
    }

    @Override
    void liberer() {
        desabonner();
    }
}
