package bourse.gui;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;

/**
 * État d'attente ou d'erreur affiché à la place d'un écran : chargement en cours, ou
 * serveur injoignable avec « Réessayer » et « Aller à l'accueil ». Remplace les fenêtres
 * d'erreur : l'utilisateur reste dans la même page et sait quoi faire.
 */
final class EtatVide extends JPanel {

    private final JLabel titre = Ui.titre(" ", 17f);
    private final JLabel message = Ui.discret(" ", 13f);
    private final JPanel boutons = Ui.transparent(new FlowLayout(FlowLayout.CENTER, 10, 0));
    private String icone;

    EtatVide(String icone, Runnable reessayer, Runnable versAccueil) {
        super(new GridBagLayout());
        setOpaque(false);
        this.icone = icone;

        JComponent pastille = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.alpha(Theme.accent(), Theme.sombre() ? 40 : 28));
                g.fillRoundRect(0, 0, 56, 56, 16, 16);
                Theme.icone(EtatVide.this.icone, 26, Theme.accent()).paintIcon(this, g, 15, 15);
                g.dispose();
            }
        };
        pastille.setPreferredSize(new Dimension(56, 56));

        titre.setHorizontalAlignment(JLabel.CENTER);
        message.setHorizontalAlignment(JLabel.CENTER);
        JButton encore = Ui.boutonPrincipal("Réessayer", null, Theme.accent());
        encore.addActionListener(e -> reessayer.run());
        JButton accueil = Ui.boutonSecondaire("Aller à l'accueil", "accueil");
        accueil.addActionListener(e -> versAccueil.run());
        boutons.add(encore);
        boutons.add(accueil);

        JPanel centre = Ui.transparent(new BorderLayout(0, 14));
        JPanel haut = Ui.transparent(new FlowLayout(FlowLayout.CENTER, 0, 0));
        haut.add(pastille);
        centre.add(haut, BorderLayout.NORTH);
        JPanel textes = Ui.transparent(new BorderLayout(0, 6));
        textes.add(titre, BorderLayout.NORTH);
        textes.add(message, BorderLayout.CENTER);
        centre.add(textes, BorderLayout.CENTER);
        centre.add(boutons, BorderLayout.SOUTH);
        add(centre);
    }

    void chargement(String texte) {
        icone = "reseau";
        titre.setText(texte);
        message.setText(" ");
        boutons.setVisible(false);
        repaint();
    }

    void erreur(String titreErreur, String explication) {
        icone = "erreur";
        titre.setText(titreErreur);
        message.setText("<html><div style='text-align:center;width:420px'>" + explication + "</div></html>");
        boutons.setVisible(true);
        repaint();
    }
}
