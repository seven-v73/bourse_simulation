#!/usr/bin/env bash
# ------------------------------------------------------------------------------
#  Cotalis — simulation boursière distribuée : lancement sous Linux et macOS
#  (sous Windows : lancer.bat, mêmes commandes)
#
#    ./lancer.sh                       lanceur graphique : rejoint le serveur trouvé sur
#                                      le réseau local, ou en démarre un sur cette machine
#    ./lancer.sh --distant HÔTE [PORT] lanceur graphique relié à un serveur précis
#    ./lancer.sh serveur [PORT] [HÔTE|auto] [PÉRIODE_MS] [PORT_WEB]   serveur seul
#    ./lancer.sh local [DURÉE_S] [PÉRIODE_MS] [CLIENTS]   simulation locale multi-activités (console)
#    ./lancer.sh reinitialiser         efface la base de données (donnees/)
#    ./lancer.sh paquet                application autonome, Java inclus (dist/)
#
#  Téléphones, tablettes et navigateurs : http://<adresse-du-serveur>:8080
#  La construction (bibliothèques, bourse.jar) est faite par outils/Construire.java,
#  le même programme sous tous les systèmes.
# ------------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$(readlink -f "$0" 2>/dev/null || echo "$0")")"

# Java : celui du PATH, sinon celui de JAVA_HOME.
JAVA=java
if ! command -v java >/dev/null 2>&1; then
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        JAVA="$JAVA_HOME/bin/java"
    else
        echo "Erreur : Java introuvable. Installez un JDK 17 ou plus récent" >&2
        echo "(paquet openjdk-17-jdk, java-17-openjdk, ou https://adoptium.net)." >&2
        exit 1
    fi
fi

case "${1:-}" in
    reinitialiser|paquet|forcer|aide)
        exec "$JAVA" outils/Construire.java "$@" ;;
esac

"$JAVA" outils/Construire.java

# Pare-feu : sans ces règles, les autres appareils du réseau ne peuvent pas se connecter.
if command -v ufw >/dev/null 2>&1 && systemctl is-active --quiet ufw 2>/dev/null; then
    echo "Pare-feu ufw actif. Pour ouvrir Cotalis au réseau local (une seule fois) :"
    echo "  sudo ufw allow 1099:1100/tcp && sudo ufw allow 8080/tcp && sudo ufw allow 8443/tcp && sudo ufw allow 4446/udp"
fi

# Gestionnaires de fenêtres en mosaïque (Hyprland, Sway, i3...) : sans cette
# variable, les fenêtres Java s'affichent vides ou grises.
export _JAVA_AWT_WM_NONREPARENTING=1

exec "$JAVA" -Dawt.useSystemAAFontSettings=lcd -Dswing.aatext=true -jar bourse.jar "$@"
