#!/usr/bin/env bash
# ------------------------------------------------------------------------------
#  Cotalis — simulation boursière distribuée : fichier de lancement unique
#
#    ./lancer.sh                       lanceur graphique : rejoint le serveur trouvé sur
#                                      le réseau local, ou en démarre un sur cette machine
#    ./lancer.sh --distant HÔTE [PORT] lanceur graphique relié à un serveur précis
#    ./lancer.sh serveur [PORT] [HÔTE|auto] [PÉRIODE_MS] [PORT_WEB]   serveur seul
#    ./lancer.sh reinitialiser         efface la base de données (donnees/)
#
#  Téléphones, tablettes et navigateurs : http://<adresse-du-serveur>:8080
#  Compile automatiquement le projet (bourse.jar) si les sources ont changé.
#  Bibliothèques (FlatLaf, Inter, JSVG, H2, QR code) : dossier lib/.
# ------------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")"

if ! command -v javac >/dev/null 2>&1; then
    echo "Erreur : JDK introuvable (javac). Installez Java 17 ou plus récent." >&2
    exit 1
fi

if [ "${1:-}" = "reinitialiser" ]; then
    rm -f donnees/cotalis.mv.db donnees/cotalis.trace.db donnees/cotalis.lock.db
    echo "Base de données effacée : les comptes de démonstration seront recréés au prochain démarrage."
    exit 0
fi

LIBS="lib/flatlaf.jar lib/flatlaf-extras.jar lib/flatlaf-fonts-inter.jar lib/jsvg.jar lib/h2.jar lib/qrcodegen.jar"
for l in $LIBS; do
    if [ ! -f "$l" ]; then
        echo "Bibliothèque manquante ($l) : téléchargement via Maven..."
        mvn -q dependency:copy-dependencies -DoutputDirectory=lib -Dmdep.stripVersion=true -DincludeScope=runtime
        break
    fi
done

if [ ! -f bourse.jar ] || [ -n "$(find src lib -newer bourse.jar -type f -print -quit)" ]; then
    echo "Compilation..."
    rm -rf out
    javac -encoding UTF-8 -cp "lib/*" -d out $(find src/main/java -name '*.java')
    cp -r src/main/resources/. out/
    printf 'Main-Class: bourse.gui.Lanceur\nClass-Path: %s\nAdd-Opens: java.desktop/sun.awt.X11\n' "$LIBS" > out/MANIFEST.MF
    jar --create --file bourse.jar --manifest out/MANIFEST.MF -C out bourse
    echo "bourse.jar prêt."
fi

# Pare-feu : sans ces règles, les autres appareils du réseau ne peuvent pas se connecter.
if command -v ufw >/dev/null 2>&1 && systemctl is-active --quiet ufw 2>/dev/null; then
    echo "Pare-feu ufw actif. Pour ouvrir Cotalis au réseau local (une seule fois) :"
    echo "  sudo ufw allow 1099:1100/tcp && sudo ufw allow 8080/tcp && sudo ufw allow 4446/udp"
fi

# Gestionnaires de fenêtres en mosaïque (Hyprland, Sway, i3...) : sans cette
# variable, les fenêtres Java s'affichent vides ou grises.
export _JAVA_AWT_WM_NONREPARENTING=1

exec java -Dawt.useSystemAAFontSettings=lcd -Dswing.aatext=true -jar bourse.jar "$@"
