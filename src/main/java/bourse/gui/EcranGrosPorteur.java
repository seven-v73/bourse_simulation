package bourse.gui;

import bourse.commun.BourseService;
import bourse.porteur.GrosPorteur;
import bourse.reseau.Reseau;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;

/**
 * Écran « Gros porteur » : formulaire d'entrée sur le marché (nom, capital), puis le poste
 * de l'investisseur. Le poste reste actif quand on change d'écran (la stratégie continue),
 * jusqu'à « Quitter le marché ».
 */
final class EcranGrosPorteur extends Ecran {

    private final CardLayout cartes = new CardLayout();
    private final JPanel corps = Ui.transparent(cartes);
    private final JTextField nom = new JTextField("Fonds Titan");
    private final JPasswordField motDePasse = new JPasswordField();
    private final JTextField capital = new JTextField("20000000");
    private final JButton entrer = Ui.boutonPrincipal("Entrer sur le marché", "eclair", new Color(0xD97706));
    private PosteGrosPorteur poste;

    EcranGrosPorteur() {
        corps.add(formulaire(), "formulaire");
        add(corps, BorderLayout.CENTER);
        enteteFormulaire();
    }

    private void enteteFormulaire() {
        entete("Gros porteur", "Entrez sur le marché avec un capital institutionnel : vos ordres font bouger les cours");
    }

    private JComponent formulaire() {
        nom.putClientProperty("JTextField.leadingIcon", Theme.icone("utilisateur", 16));
        capital.putClientProperty("JTextField.leadingIcon", Theme.icone("pieces", 16));
        motDePasse.putClientProperty("JTextField.leadingIcon", Theme.icone("cadenas", 16));
        motDePasse.putClientProperty("JTextField.placeholderText", "6 caractères au moins pour un nouveau compte");
        nom.putClientProperty("FlatLaf.style", "margin: 7,8,7,8");
        motDePasse.putClientProperty("FlatLaf.style", "showRevealButton: true; margin: 7,8,7,8");
        capital.putClientProperty("FlatLaf.style", "margin: 7,8,7,8");
        nom.addActionListener(e -> entrer());
        motDePasse.addActionListener(e -> entrer());
        capital.addActionListener(e -> entrer());
        entrer.addActionListener(e -> entrer());

        Surface carte = new Surface(new GridBagLayout()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(460, super.getPreferredSize().height);
            }
        };
        carte.setBorder(BorderFactory.createEmptyBorder(26, 30, 26, 30));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 18, 0);
        carte.add(pastille(), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 4, 0);
        carte.add(Ui.titre("Investisseur institutionnel", 18f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 20, 0);
        carte.add(Ui.discret("<html>Vos ordres massifs déplacent les cours, et donc la valeur<br>"
                + "des portefeuilles de tous les clients des banques.</html>", 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        carte.add(Ui.discret("Nom", 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        carte.add(nom, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        carte.add(Ui.discret("Mot de passe", 12.5f), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 12, 0);
        carte.add(motDePasse, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 6, 0);
        carte.add(Ui.discret("Capital initial (€) · nouveau compte uniquement", 12.5f), c);
        c.gridy++;
        carte.add(capital, c);
        JPanel puces = Ui.ligne(6);
        for (String[] pr : new String[][]{{"5 M€", "5000000"}, {"20 M€", "20000000"}, {"100 M€", "100000000"}}) {
            JButton b = Ui.puce(pr[0]);
            b.addActionListener(e -> capital.setText(pr[1]));
            puces.add(b);
        }
        c.gridy++;
        c.insets = new Insets(0, -6, 20, 0);
        carte.add(puces, c);
        c.gridy++;
        c.insets = new Insets(0, 0, 0, 0);
        carte.add(entrer, c);

        JPanel centre = Ui.transparent(new GridBagLayout());
        centre.add(carte);
        return centre;
    }

    private static JComponent pastille() {
        JComponent i = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setPaint(new GradientPaint(0, 0, new Color(0xFBBF24), 44, 44, new Color(0xD97706)));
                g.fillRoundRect(0, 0, 44, 44, 13, 13);
                Theme.icone("eclair", 24, Color.WHITE).paintIcon(this, g, 10, 10);
                g.dispose();
            }
        };
        i.setPreferredSize(new Dimension(44, 44));
        i.setMinimumSize(new Dimension(44, 44));
        JPanel p = Ui.transparent(new BorderLayout());
        p.add(i, BorderLayout.WEST);
        return p;
    }

    @Override
    void afficher(String sousPage) {
        if (poste != null) {
            poste.majEntete();
        } else {
            enteteFormulaire();
            nom.requestFocusInWindow();
        }
    }

    private void entrer() {
        if (!entrer.isEnabled()) {
            return;
        }
        double montant;
        try {
            montant = Double.parseDouble(capital.getText().replace(" ", "").replace(" ", "").replace(',', '.'));
        } catch (NumberFormatException ex) {
            Toast.erreur(this, "Capital invalide", capital.getText());
            return;
        }
        String n = nom.getText().trim();
        String mdp = new String(motDePasse.getPassword());
        String h = app.hote();
        int p = app.port();
        entrer.setEnabled(false);
        entrer.setText("Connexion au marché…");
        Ui.enFond(this, () -> {
            BourseService b = (BourseService) Reseau.registre(h, p).lookup(BourseService.NOM_REGISTRE);
            return new GrosPorteur(b, n, mdp, montant);
        }, porteur -> {
            remettreBouton();
            motDePasse.setText("");
            poste = new PosteGrosPorteur(this, porteur);
            corps.add(poste, "poste");
            cartes.show(corps, "poste");
            poste.majEntete();
            poste.demarrer();
            app.indiquer("porteur", Theme::hausse);
        }, ex -> {
            remettreBouton();
            Ui.erreur(this, ex);
        });
    }

    private void remettreBouton() {
        entrer.setEnabled(true);
        entrer.setText("Entrer sur le marché");
    }

    /** La stratégie automatique démarre ou s'arrête : pastille de la barre latérale. */
    void strategie(boolean active) {
        if (poste != null) {
            app.indiquer("porteur", active ? Theme::ambre : Theme::hausse);
        }
    }

    /** « Quitter le marché » : arrêt de la stratégie, retour au formulaire. */
    void quitterMarche() {
        if (fermerPoste()) {
            Toast.info(this, "Vous avez quitté le marché", "Vos positions restent enregistrées sur le serveur.");
        }
    }

    /** Le marché a clos la session (durée maximale atteinte) : retour au formulaire. */
    void sessionExpiree(String message) {
        if (fermerPoste()) {
            Toast.erreur(this, "Session expirée", message + " Vos positions restent enregistrées.");
        }
    }

    private boolean fermerPoste() {
        if (poste == null) {
            return false;
        }
        poste.fermer();
        corps.remove(poste);
        poste = null;
        app.indiquer("porteur", null);
        cartes.show(corps, "formulaire");
        enteteFormulaire();
        return true;
    }

    @Override
    void liberer() {
        if (poste != null) {
            poste.fermer();
        }
    }
}
