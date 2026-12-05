package bourse.client;

import bourse.commun.EtatCompte;
import bourse.commun.EtatPortefeuille;
import bourse.commun.ExecutionOrdre;
import bourse.commun.InfoTitre;
import bourse.commun.Operation;
import bourse.commun.PositionInfo;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Mise en forme console partagée par les programmes clients. */
public final class Affichage {

    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss");
    private static final String VERT = "\u001B[32m";
    private static final String ROUGE = "\u001B[31m";
    private static final String RAZ = "\u001B[0m";

    private Affichage() {
    }

    public static String euros(double montant) {
        return String.format(Locale.FRANCE, "%,.2f €", montant).replace(' ', ' ').replace(' ', ' ');
    }

    /** Pourcentage signé, coloré en vert ou rouge. */
    public static String pourcent(double p) {
        String couleur = p > 0.005 ? VERT : p < -0.005 ? ROUGE : "";
        return couleur + String.format(Locale.FRANCE, "%+6.2f %%", p) + (couleur.isEmpty() ? "" : RAZ);
    }

    public static String tableauCours(List<InfoTitre> titres) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%-6s %-30s %-10s %14s %9s  %s%n", "Code", "Libellé", "Type", "Cours", "Var.", "Détails"));
        for (InfoTitre t : titres) {
            sb.append(String.format("%-6s %-30s %-10s %14s %s  %s%n", t.code(), t.libelle(), t.type().libelle(),
                    euros(t.cours()), pourcent(t.variation()), t.details()));
        }
        return sb.toString();
    }

    public static String compte(EtatCompte e) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%s — %s%n", e.titulaire(), e.etablissement()));
        for (EtatPortefeuille p : e.portefeuilles()) {
            sb.append(String.format("  Portefeuille « %s » : %s (plus-value %s)%n",
                    p.nom(), euros(p.valeur()), euros(p.plusValue())));
            for (PositionInfo l : p.positions()) {
                sb.append(String.format("    %-6s %8d x %12s = %14s   PRU %12s  %s%n", l.code(), l.quantite(),
                        euros(l.coursActuel()), euros(l.valeur()), euros(l.prixRevient()),
                        pourcent(l.plusValuePourcent())));
            }
        }
        sb.append(String.format("  Liquidités   : %s%n", euros(e.liquidites())));
        sb.append(String.format("  Valeur titres: %s%n", euros(e.valeurTitres())));
        sb.append(String.format("  TOTAL        : %s%n", euros(e.valeurTotale())));
        return sb.toString();
    }

    public static String execution(ExecutionOrdre e) {
        return String.format("Exécuté : %s %d %s à %s (brut %s, frais %s, net %s) — cours %s -> %s (%s)",
                e.sens(), e.quantite(), e.code(), euros(e.prixUnitaire()), euros(e.montantBrut()),
                euros(e.frais()), euros(e.montantNet()), euros(e.coursAvant()), euros(e.coursApres()),
                pourcent(e.impactPourcent()));
    }

    /** Comme {@link #execution}, sans codes couleur (journaux, interface graphique). */
    public static String executionSimple(ExecutionOrdre e) {
        return String.format(Locale.FRANCE, "%s %d %s à %s (net %s) — cours %s -> %s (%+.2f %%)",
                e.sens(), e.quantite(), e.code(), euros(e.prixUnitaire()), euros(e.montantNet()),
                euros(e.coursAvant()), euros(e.coursApres()), e.impactPourcent());
    }

    public static String historique(List<Operation> ops) {
        StringBuilder sb = new StringBuilder();
        for (Operation o : ops) {
            sb.append(String.format("  %s  %-55s %16s%n", HEURE.format(o.date()), o.libelle(), euros(o.montant())));
        }
        return sb.toString();
    }
}
