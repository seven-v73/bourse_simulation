package bourse.gui;

import io.nayuki.qrcodegen.QrCode;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URI;

/**
 * Carte « Téléphones et tablettes » du lanceur : QR code de l'interface web, à scanner
 * avec l'appareil photo d'un téléphone connecté au même réseau. Un clic ouvre la page
 * dans le navigateur de l'ordinateur.
 */
final class CarteQr extends Surface {

    private String adresse;
    private QrCode qr;
    private final JLabel lien = new JLabel("En attente du serveur…");

    CarteQr() {
        super(new BorderLayout(0, 8));
        interactive();
        setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        setToolTipText("Ouvrir l'interface web dans le navigateur");

        JPanel textes = Ui.transparent(new BorderLayout(0, 3));
        textes.add(Ui.titre("Téléphones et tablettes", 15.5f), BorderLayout.NORTH);
        textes.add(Ui.discret("Scannez avec l'appareil photo", 12f), BorderLayout.SOUTH);
        add(textes, BorderLayout.NORTH);

        JComponent vue = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                peindreQr((Graphics2D) g0.create(), getWidth(), getHeight());
            }
        };
        add(vue, BorderLayout.CENTER);

        lien.setFont(Theme.police(Font.BOLD, 12.5f));
        lien.setForeground(Theme.accent());
        Theme.surChangement(() -> lien.setForeground(Theme.accent()));
        JButton copier = Ui.boutonIcone("copier", "Copier l'adresse");
        copier.addActionListener(e -> copier());
        JPanel bas = Ui.transparent(new BorderLayout(6, 0));
        bas.add(lien, BorderLayout.CENTER);
        bas.add(copier, BorderLayout.EAST);
        add(bas, BorderLayout.SOUTH);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                ouvrir();
            }
        });
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /** Adresse de l'interface web (null : indisponible). */
    void definir(String adresseWeb) {
        adresse = adresseWeb;
        qr = adresseWeb == null ? null : QrCode.encodeText(adresseWeb, QrCode.Ecc.MEDIUM);
        lien.setText(adresseWeb == null ? "Interface web indisponible" : adresseWeb.replaceFirst("^https?://", ""));
        repaint();
    }

    boolean definie() {
        return adresse != null;
    }

    private void peindreQr(Graphics2D g, int l, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int cote = Math.min(l, h);
        if (cote < 40) {
            g.dispose();
            return;
        }
        int x0 = (l - cote) / 2;
        int y0 = (h - cote) / 2;
        // Fond toujours clair : les lecteurs de QR code attendent des modules sombres sur fond clair.
        g.setColor(Color.WHITE);
        g.fillRoundRect(x0, y0, cote, cote, 14, 14);
        if (qr != null) {
            int modules = qr.size + 4; // zone de silence de 2 modules
            int px = Math.max(1, cote / modules);
            int dx = x0 + (cote - px * qr.size) / 2;
            int dy = y0 + (cote - px * qr.size) / 2;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            g.setColor(new Color(0x0B1B34));
            for (int y = 0; y < qr.size; y++) {
                for (int x = 0; x < qr.size; x++) {
                    if (qr.getModule(x, y)) {
                        g.fillRect(dx + x * px, dy + y * px, px, px);
                    }
                }
            }
        } else {
            g.setColor(new Color(0x94A3B8));
            g.setFont(Theme.police(Font.PLAIN, 11.5f));
            String t = "QR code";
            g.drawString(t, x0 + (cote - g.getFontMetrics().stringWidth(t)) / 2, y0 + cote / 2 + 4);
        }
        g.dispose();
    }

    private void ouvrir() {
        if (adresse == null) {
            return;
        }
        String cible = adresse;
        Component parent = this;
        new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(URI.create(cible));
                } else {
                    new ProcessBuilder("xdg-open", cible).start();
                }
            } catch (Exception e) {
                javax.swing.SwingUtilities.invokeLater(() -> Toast.info(parent, "Navigateur introuvable", "Ouvrez " + cible));
            }
        }, "navigateur").start();
    }

    private void copier() {
        if (adresse != null) {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(adresse), null);
            Toast.succes(this, "Adresse copiée", adresse);
        }
    }
}
