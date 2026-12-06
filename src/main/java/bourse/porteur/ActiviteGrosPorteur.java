package bourse.porteur;

import bourse.commun.BourseException;
import bourse.commun.BourseService;
import bourse.commun.EtatCompte;
import bourse.commun.InfoRobot;
import bourse.commun.Sens;
import bourse.commun.SessionExpiree;
import bourse.espace.EspaceService;
import bourse.espace.entrees.OrdreBloc;
import bourse.espace.entrees.ResultatOrdre;
import bourse.porteur.strategie.Contexte;
import bourse.porteur.strategie.Decision;
import bourse.porteur.strategie.Strategie;

import java.rmi.RemoteException;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gros porteur automatique : une activité (un fil) par gros porteur, qui applique sa
 * stratégie à chaque tour. Ses ordres passent par l'espace de tuples : il y dépose un
 * {@link OrdreBloc}, que l'exécuteur du marché prend et exécute, puis il prend le
 * {@link ResultatOrdre} qui lui est destiné.
 */
public final class ActiviteGrosPorteur {

    private final String nom;
    private final Strategie strategie;
    private final EspaceService espace;
    private final BourseService bourse;
    private final Callable<String> ouvrirSession;
    private final long periodeMs;
    private final Random alea = new Random();
    private final AtomicInteger ordres = new AtomicInteger();
    private volatile boolean actif;
    private volatile boolean arrete;
    private volatile String dernierOrdre = "";
    private volatile String jeton;
    private volatile double valeur;
    private Thread fil;

    /**
     * @param ouvrirSession ouvre (ou rouvre) la session du gros porteur sur le marché et rend son jeton
     */
    public ActiviteGrosPorteur(String nom, Strategie strategie, EspaceService espace, BourseService bourse,
                               Callable<String> ouvrirSession, long periodeMs) {
        this.nom = nom;
        this.strategie = strategie;
        this.espace = espace;
        this.bourse = bourse;
        this.ouvrirSession = ouvrirSession;
        this.periodeMs = periodeMs;
    }

    public String nom() {
        return nom;
    }

    public synchronized void demarrer(boolean actifAuDemarrage) {
        actif = actifAuDemarrage;
        if (fil == null) {
            fil = new Thread(this::boucle, "gros-porteur-" + nom);
            fil.setDaemon(true);
            fil.start();
        }
    }

    public void activer(boolean oui) {
        actif = oui;
        System.out.printf("[Gros porteur] %s : stratégie « %s » %s%n", nom, strategie.nom(), oui ? "activée" : "suspendue");
    }

    public boolean actif() {
        return actif;
    }

    public void arreter() {
        arrete = true;
        Thread t = fil;
        if (t != null) {
            t.interrupt();
        }
    }

    public InfoRobot info() {
        return new InfoRobot(nom, strategie.nom(), strategie.description(), actif, valeur, ordres.get(), dernierOrdre);
    }

    private void boucle() {
        while (!arrete) {
            try {
                Thread.sleep(periodeMs + alea.nextInt((int) Math.max(1, periodeMs / 2)));
                if (jeton == null) {
                    jeton = ouvrirSession.call();
                }
                EtatCompte compte = bourse.compteGrosPorteur(jeton);
                valeur = compte.valeurTotale();
                if (!actif) {
                    continue;
                }
                Contexte ctx = new Contexte(bourse.listerTitres(), bourse.historiques(), compte, alea);
                for (Decision d : strategie.decider(ctx)) {
                    passer(d);
                }
            } catch (InterruptedException e) {
                return;
            } catch (SessionExpiree e) {
                jeton = null; // la session sera rouverte au tour suivant
            } catch (BourseException | RemoteException e) {
                dernierOrdre = "Erreur : " + e.getMessage();
            } catch (Exception e) {
                dernierOrdre = "Erreur : " + e;
                System.err.printf("[Gros porteur] %s : %s%n", nom, e);
            }
        }
    }

    private void passer(Decision d) throws RemoteException, InterruptedException {
        String demande = UUID.randomUUID().toString();
        espace.ecrire(new OrdreBloc(demande, nom, jeton, d.code(), d.sens(), d.quantite()), 30_000);
        ResultatOrdre r = espace.prendre(new ResultatOrdre(demande), 15_000);
        if (r == null) {
            dernierOrdre = "Sans réponse du marché : " + d.motif();
            return;
        }
        if (Boolean.TRUE.equals(r.execute)) {
            ordres.incrementAndGet();
            dernierOrdre = String.format(java.util.Locale.FRANCE, "%s %,d %s à %.2f € (%s)",
                    d.sens() == Sens.ACHAT ? "Achat" : "Vente", d.quantite(), d.code(), r.prix, d.motif());
        } else {
            dernierOrdre = "Refusé : " + r.message;
        }
    }

    /** Résumé des activités, pour le journal. */
    public static String resume(List<ActiviteGrosPorteur> activites) {
        StringBuilder sb = new StringBuilder();
        for (ActiviteGrosPorteur a : activites) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(a.nom).append(" (").append(a.strategie.nom()).append(')');
        }
        return sb.toString();
    }
}
