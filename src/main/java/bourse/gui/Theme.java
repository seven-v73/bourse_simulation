package bourse.gui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.extras.FlatAnimatedLafChange;
import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.formdev.flatlaf.util.ColorFunctions;

import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * Système visuel : thème FlatLaf (clair ou sombre, bascule animée), police Inter,
 * palette des hausses / baisses et couleurs de surface.
 *
 * <p>Les composants dessinés à la main lisent toujours leurs couleurs ici au moment
 * du dessin : ils suivent donc automatiquement un changement de thème.
 */
final class Theme {

    private static final Preferences PREFS = Preferences.userNodeForPackage(Theme.class);
    private static final List<Runnable> ECOUTEURS = new ArrayList<>();
    private static boolean sombre = true;

    /** Palette catégorielle (donut, légendes). */
    private static final Color[] PALETTE = {
        new Color(0x2563EB), new Color(0x22C55E), new Color(0xF59E0B), new Color(0x06B6D4),
        new Color(0xEC4899), new Color(0x8B5CF6), new Color(0xEF4444), new Color(0x14B8A6),
        new Color(0xF97316), new Color(0x84CC16)};

    private Theme() {
    }

    static void installer() {
        FlatInterFont.install();
        FlatLaf.setPreferredFontFamily(FlatInterFont.FAMILY);
        FlatLaf.setPreferredLightFontFamily(FlatInterFont.FAMILY_LIGHT);
        FlatLaf.setPreferredSemiboldFontFamily(FlatInterFont.FAMILY_SEMIBOLD);
        FlatLaf.setGlobalExtraDefaults(Map.of("@accentColor", "#2563EB"));
        sombre = PREFS.getBoolean("sombre", true);
        appliquer();
    }

    private static void appliquer() {
        if (sombre) {
            FlatMacDarkLaf.setup();
        } else {
            FlatMacLightLaf.setup();
        }
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 12);
        UIManager.put("TextComponent.arc", 12);
        UIManager.put("CheckBox.arc", 6);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("Table.rowHeight", 34);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
        UIManager.put("TableHeader.height", 32);
        UIManager.put("TableHeader.cellMargins", new java.awt.Insets(2, 12, 2, 12));
        UIManager.put("TableHeader.separatorColor", new Color(0, 0, 0, 0));
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Button.innerFocusWidth", 0);
        UIManager.put("SplitPaneDivider.style", "plain");
        UIManager.put("SplitPane.dividerSize", 8);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("ToolTip.border", javax.swing.BorderFactory.createEmptyBorder(6, 8, 6, 8));
    }

    static boolean sombre() {
        return sombre;
    }

    /** Bascule clair / sombre avec un fondu animé de toute l'interface. */
    static void basculer() {
        sombre = !sombre;
        PREFS.putBoolean("sombre", sombre);
        FlatAnimatedLafChange.showSnapshot();
        appliquer();
        FlatLaf.updateUI();
        FlatAnimatedLafChange.hideSnapshotWithAnimation();
        ECOUTEURS.forEach(Runnable::run);
    }

    /** Appelé après chaque changement de thème (pour les icônes, notamment). */
    static void surChangement(Runnable r) {
        ECOUTEURS.add(r);
    }

    // ------------------------------------------------------------------ couleurs

    static Color hausse() {
        return sombre ? new Color(0x22C55E) : new Color(0x16A34A);
    }

    static Color baisse() {
        return sombre ? new Color(0xF87171) : new Color(0xDC2626);
    }

    /** Vert et rouge plus soutenus, pour le texte blanc des boutons. */
    static Color boutonHausse() {
        return new Color(0x16A34A);
    }

    static Color boutonBaisse() {
        return new Color(0xDC2626);
    }

    static Color accent() {
        return new Color(0x2563EB);
    }

    static Color ambre() {
        return new Color(0xF59E0B);
    }

    static Color couleur(double valeur) {
        return valeur > 1e-9 ? hausse() : valeur < -1e-9 ? baisse() : texteDiscret();
    }

    static Color fond() {
        return UIManager.getColor("Panel.background");
    }

    /** Fond des cartes, légèrement détaché du fond de fenêtre. */
    static Color surface() {
        Color f = fond();
        return sombre ? ColorFunctions.lighten(f, 0.035f) : Color.WHITE;
    }

    /** Fond au survol d'une carte. */
    static Color surfaceSurvol() {
        Color f = fond();
        return sombre ? ColorFunctions.lighten(f, 0.07f) : ColorFunctions.darken(Color.WHITE, 0.02f);
    }

    /** Fond de la barre latérale. */
    static Color laterale() {
        Color f = fond();
        return sombre ? ColorFunctions.darken(f, 0.03f) : ColorFunctions.darken(f, 0.02f);
    }

    static Color bordure() {
        Color c = UIManager.getColor("Component.borderColor");
        return sombre ? ColorFunctions.lighten(fond(), 0.08f) : (c != null ? c : Color.LIGHT_GRAY);
    }

    static Color texte() {
        return UIManager.getColor("Label.foreground");
    }

    static Color texteDiscret() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : Color.GRAY;
    }

    static Color grille() {
        return sombre ? new Color(255, 255, 255, 18) : new Color(0, 0, 0, 16);
    }

    static Color paletteCategorie(int i) {
        return PALETTE[Math.floorMod(i, PALETTE.length)];
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    // ------------------------------------------------------------------ polices et icônes

    /** Police Inter ; {@code Font.BOLD} donne la graisse semi-grasse, plus élégante. */
    static Font police(int style, float taille) {
        String famille = style == Font.BOLD ? FlatInterFont.FAMILY_SEMIBOLD : FlatInterFont.FAMILY;
        return new Font(famille, Font.PLAIN, Math.round(taille)).deriveFont(taille);
    }

    static Font chiffres(float taille) {
        return new Font(FlatInterFont.FAMILY_SEMIBOLD, Font.PLAIN, Math.round(taille)).deriveFont(taille);
    }

    /** Icône SVG teintée de la couleur du texte courant (suit le thème). */
    static FlatSVGIcon icone(String nom, int taille) {
        FlatSVGIcon i = new FlatSVGIcon("bourse/gui/icones/" + nom + ".svg", taille, taille);
        i.setColorFilter(new FlatSVGIcon.ColorFilter(c -> texte()));
        return i;
    }

    /** Icône SVG d'une couleur fixe. */
    static FlatSVGIcon icone(String nom, int taille, Color couleur) {
        FlatSVGIcon i = new FlatSVGIcon("bourse/gui/icones/" + nom + ".svg", taille, taille);
        i.setColorFilter(new FlatSVGIcon.ColorFilter(c -> couleur));
        return i;
    }
}
