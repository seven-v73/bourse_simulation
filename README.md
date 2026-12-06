<p align="center">
  <img src="docs/banniere.png" alt="Cotalis : simulation boursière distribuée" width="100%">
</p>

<p align="center">
  <img alt="Java 17" src="https://img.shields.io/badge/Java-17-2563EB?logo=openjdk&logoColor=white">
  <img alt="Java RMI" src="https://img.shields.io/badge/R%C3%A9seau-Java%20RMI-2563EB">
  <img alt="Swing et FlatLaf 3.8" src="https://img.shields.io/badge/UI-Swing%20%2B%20FlatLaf%203.8-2563EB">
  <img alt="Web sans framework" src="https://img.shields.io/badge/Web-HTML%2FCSS%2FJS%20%2B%20SSE-2563EB">
  <img alt="HTTPS" src="https://img.shields.io/badge/HTTPS-TLS%20auto--sign%C3%A9-2563EB">
  <img alt="Base H2 2.4" src="https://img.shields.io/badge/Base-H2%202.4-0B1B34">
  <img alt="100 tests JUnit 6" src="https://img.shields.io/badge/Tests-100%20%C2%B7%20JUnit%206-10B981?logo=junit5&logoColor=white">
  <img alt="Windows, Linux, macOS" src="https://img.shields.io/badge/Plateformes-Windows%20%C2%B7%20Linux%20%C2%B7%20macOS-64748B">
  <img alt="Application autonome" src="https://img.shields.io/badge/Paquet-jpackage%20(Java%20inclus)-64748B?logo=openjdk&logoColor=white">
</p>

**Cotalis** simule un marché d'actions et d'obligations partagé entre plusieurs
machines.

- Des **banques** gèrent les portefeuilles de leurs **clients**, et ceux-ci passent leurs ordres à distance.
- Des **gros porteurs** passent des ordres massifs qui déplacent les cours.
- Chaque mouvement est poussé en temps réel à tous les postes connectés. La valeur des portefeuilles de chaque client évolue donc sous ses yeux.
- **Tous les appareils du réseau local** peuvent se connecter : les ordinateurs avec l'application Java (RMI), et les téléphones, tablettes ou PC sans Java avec une interface web adaptée au mobile.
- Comptes, portefeuilles, ordres et cours sont enregistrés dans une **base de données H2**. Une opération n'est confirmée qu'une fois écrite sur disque ; si la base refuse une écriture, l'utilisateur en est averti et le compte est réécrit automatiquement. Tout est retrouvé au redémarrage du serveur.
- Mots de passe hachés avec **PBKDF2**, sessions qui expirent, tentatives limitées, montants **au centime**, **HTTPS** pour l'interface web et filtrage des objets reçus par RMI.

<p align="center">
  <img src="docs/demo-salle-de-marche.gif" alt="Salle de marché en direct : tuiles, bandeau et courbe animés" width="88%">
</p>

---

## Sommaire

- [Sommaire](#sommaire)
- [Fonctionnalités](#fonctionnalités)
- [Captures d'écran](#captures-décran)
- [Démarrage rapide](#démarrage-rapide)
  - [Autres modes](#autres-modes)
  - [Application autonome](#application-autonome)
- [Accès depuis tous les appareils](#accès-depuis-tous-les-appareils)
- [Stack technique](#stack-technique)
  - [Par couche](#par-couche)
  - [Dépendances](#dépendances)
  - [Pourquoi ces choix](#pourquoi-ces-choix)
  - [Prérequis](#prérequis)
- [Architecture](#architecture)
- [Exigences du sujet : les trois étapes](#exigences-du-sujet--les-trois-étapes)
- [Base de données](#base-de-données)
- [Points techniques](#points-techniques)
- [Tests](#tests)
- [Structure du projet](#structure-du-projet)
- [Identité visuelle](#identité-visuelle)
- [Choix et limites](#choix-et-limites)
- [Auteur](#auteur)

## Fonctionnalités

| Rôle | Ce qu'il peut faire |
|---|---|
| **Client bancaire** | Se connecter à sa banque et suivre un tableau de bord en direct : valeur totale, liquidités, plus-values latentes, répartition et **courbe d'évolution du patrimoine**. Gérer plusieurs portefeuilles (par exemple Principal et PEA), acheter et vendre au marché avec un récapitulatif des frais, ou placer des **ordres à cours limité et stop** que la banque exécute quand le cours les atteint. Déposer et retirer des fonds, consulter l'historique des opérations. **Virer** de l'argent à un client de sa banque ou de l'autre. Régler sa **gestion différenciée** : découvert autorisé, virement automatique du portefeuille vers le compte. Passer des **ordres à terme**, réglés en fin de mois simulé. Lire sa **messagerie** : alertes, virements reçus, avis des gros porteurs. Voir le **graphique des composantes** de son portefeuille avec les interventions des gros porteurs. **Clôturer** son compte. |
| **Administrateur** | Lister tous les comptes des deux banques. Fermer les comptes négatifs depuis N jours. Régler N, M et le seuil des alertes. Suspendre ou réactiver les gros porteurs automatiques. Consulter le journal des requêtes à en-tête et le contenu de l'espace de tuples. Disponible dans l'application Java et sur le web (`#/admin`). |
| **Gros porteur** | Entrer sur le marché avec un compte protégé par mot de passe. Passer des ordres de bloc dont l'impact est visible immédiatement chez tous les clients. Activer une stratégie automatique choisie dans une liste : cycle accumulation / distribution, suiveur de tendance, contrarien ou aléatoire. Suivre un journal coloré des exécutions. |
| **Salle de marché** | Voir un bandeau défilant, une carte des titres teintée selon leur variation et un graphique détaillé avec réticule au survol. |
| **Navigateur / mobile** | Se connecter ou **ouvrir un compte** depuis un téléphone, suivre son portefeuille et son évolution en direct, passer des ordres au marché, limités ou stop depuis une feuille glissante, annuler un ordre en attente, consulter l'historique. En HTTP ou en HTTPS. La salle de marché est consultable sans compte. |
| **Serveur** | Coter les titres périodiquement, exécuter les ordres (y compris les ordres en attente dès qu'ils sont déclenchés), verser les coupons et diffuser les cours et les comptes aux abonnés. Enregistrer chaque changement en base, et s'annoncer sur le réseau local. |

Quelques détails de l'interface :

- **Une seule fenêtre.** La barre latérale, l'en-tête et le bandeau des cours restent les mêmes sur tous les écrans (Accueil, Espace client, Gros porteur, Salle de marché). Rien ne s'ouvre dans une autre fenêtre : connexion, dépôts, retraits et nouveaux portefeuilles se font sur place.
- **Navigation avec retour.** Le bouton ← de l'en-tête (ou Alt+←) revient à l'écran ou à l'onglet précédent. Une session client ou un poste de gros porteur reste ouvert quand on change d'écran, signalé par une pastille dans la barre latérale.
- **Serveur injoignable ?** L'écran l'indique sur place, avec « Réessayer » et « Aller à l'accueil ».
- **Session expirée ?** L'espace client revient au formulaire de connexion avec un message, sans fenêtre d'erreur.
- **Ordres en attente.** L'onglet *Ordres* les liste avec le cours actuel ; une notification annonce leur exécution, ou leur annulation par la banque si les fonds manquent au moment du déclenchement.

- Toutes les valeurs s'animent quand elles changent, et les cellules des tableaux clignotent en vert ou en rouge.
- La bascule entre thème clair et sombre se fait en fondu, et le choix est mémorisé.
- Les notifications apparaissent sous forme de toasts.
- Animations, transitions et composants (carte de KPI, donut, sparkline, interrupteur…) sont dessinés sur mesure, à environ 60 images par seconde.

## Captures d'écran

<table>
  <tr>
    <td width="50%"><img src="docs/captures/client-tableau-de-bord.png" alt="Tableau de bord du client"><br><sub><b>Espace client</b> : KPI animés, positions, répartition, évolution du patrimoine, panneau d'ordres permanent</sub></td>
    <td width="50%"><img src="docs/captures/client-marche.png" alt="Page Marché du client"><br><sub><b>Marché</b> : cotations, graphique, ordre stop (stop-loss) en préparation</sub></td>
  </tr>
  <tr>
    <td><img src="docs/captures/client-ordres.png" alt="Ordres en attente"><br><sub><b>Ordres</b> : ordres limités et stop en attente, annulation, historique du compte</sub></td>
    <td><img src="docs/captures/web/bureau-ordres.png" alt="Ordres dans l'interface web"><br><sub>Les mêmes ordres dans l'<b>interface web</b>, depuis n'importe quel navigateur</sub></td>
  </tr>
  <tr>
    <td><img src="docs/captures/gros-porteur.png" alt="Poste du gros porteur"><br><sub><b>Gros porteur</b> : ordres de bloc, stratégie automatique, journal des ordres</sub></td>
    <td><img src="docs/captures/salle-de-marche.png" alt="Salle de marché"><br><sub><b>Salle de marché</b> : tuiles teintées selon la variation, bandeau défilant</sub></td>
  </tr>
  <tr>
    <td><img src="docs/captures/client-tableau-de-bord-clair.png" alt="Tableau de bord en thème clair"><br><sub><b>Thème clair</b>, appliqué en fondu et mémorisé</sub></td>
    <td><img src="docs/captures/salle-de-marche-clair.png" alt="Salle de marché en thème clair"><br><sub>La salle de marché en thème clair</sub></td>
  </tr>
  <tr>
    <td><img src="docs/captures/lanceur.png" alt="Accueil"><br><sub><b>Accueil</b> : serveur intégré, accès aux trois espaces, QR code, journal du serveur</sub></td>
    <td><img src="docs/captures/connexion.png" alt="Connexion"><br><sub><b>Connexion</b>, dans l'espace client : choix de la banque et comptes de démonstration</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/demo-client.gif" alt="Espace client : les cours et la valeur du portefeuille évoluent en direct" width="80%">
</p>

## Démarrage rapide

Cotalis fonctionne de la même façon sous **Windows** et sous **Linux** (et macOS).
Deux possibilités :

**1. Application autonome, sans rien installer.** Récupérez l'archive de votre système
(`Cotalis-2.0-windows-x64.zip` ou `Cotalis-2.0-linux-x64.tar.gz`, voir
[Application autonome](#application-autonome)), décompressez-la, puis lancez :

| Windows | Linux |
|---|---|
| `Cotalis\Cotalis.exe` (double-clic) | `Cotalis/Cotalis.sh` ou `Cotalis/bin/Cotalis` |

Java est inclus dans l'archive.

**2. Depuis les sources**, avec un JDK 17 ou plus récent
([Eclipse Temurin](https://adoptium.net) par exemple ; sous Windows, cochez *Set
JAVA_HOME* et *Add to PATH* pendant l'installation) :

| Windows | Linux / macOS |
|---|---|
| double-clic sur `lancer.bat`, ou `lancer.bat` dans un terminal | `./lancer.sh` |

Le script compile le projet si besoin (dans `bourse.jar`) puis ouvre l'application. Ni
Maven ni Internet ne sont nécessaires : les bibliothèques sont fournies dans `lib/`, et
celles qui manqueraient sont téléchargées depuis Maven Central puis vérifiées par leur
empreinte SHA-256.

- Si un serveur Cotalis tourne déjà sur une autre machine du réseau, l'application le rejoint.
- Sinon, elle en démarre un sur cette machine, avec sa base de données et son interface web.

Tout se passe dans une seule fenêtre : la barre latérale mène à l'espace client, au
gros porteur et à la salle de marché, et le bouton ← revient en arrière. Pour plusieurs
clients en même temps, lancez l'application sur d'autres postes (elle rejoint le même
serveur) ou utilisez l'interface web. On peut aussi scanner le QR code avec un téléphone.

Comptes de démonstration :

| Banque | Identifiant / mot de passe | Courtage |
|---|---|---|
| BanqueAlpha | `alice` / `alice`, `bob` / `bob` | 0,20 % (minimum 1,50 €) |
| CreditNord | `claire` / `claire` | 0,35 % (minimum 1,00 €) |

Un nouveau compte (client ou gros porteur) demande un mot de passe de 6 caractères au
moins. Un gros porteur choisit le sien à sa première entrée sur le marché, avec un
capital compris entre 100 000 € et 100 M€ ; ensuite, le nom seul ne suffit plus.

### Autres modes

Les commandes sont les mêmes avec `lancer.bat` sous Windows :

```bash
./lancer.sh serveur                          # serveur seul, sans interface (adresse détectée)
./lancer.sh local 60 400 6                   # simulation locale multi-activités (60 s, 1 jour = 400 ms, 6 clients)
./lancer.sh --distant 192.168.1.10 1099      # poste relié à un serveur précis
./lancer.sh reinitialiser                    # efface la base : données de démo recréées
./lancer.sh paquet                           # application autonome, Java inclus (dist/)
```

### Application autonome

```bash
./lancer.sh paquet          # Linux / macOS
lancer.bat paquet           # Windows
```

Cette commande crée, pour le système sur lequel on la lance, une application qui
embarque son propre Java (réduit aux modules utiles, environ 90 Mo) :

| | Windows | Linux |
|---|---|---|
| Dossier | `dist\Cotalis\` | `dist/Cotalis/` |
| Interface graphique | `Cotalis.exe` | `bin/Cotalis`, ou `Cotalis.sh` (fenêtres en mosaïque) |
| Serveur seul, avec console | `Cotalis-serveur.exe` | `bin/Cotalis-serveur` |
| Archive à partager | `dist\Cotalis-2.0-windows-x64.zip` | `dist/Cotalis-2.0-linux-x64.tar.gz` (≈ 35 Mo) |

Il suffit de copier l'archive sur une autre machine du même système et de la
décompresser : pas d'installation, pas de droits administrateur. `jpackage` ne fait pas
de compilation croisée : construisez l'archive Windows sous Windows, et l'archive Linux
sous Linux. Préférez un JDK récent pour cette étape : avec le JDK 17, le lanceur Linux
généré par `jpackage` affiche au démarrage un message sans conséquence (« pure virtual
method called »), absent avec les versions suivantes.

**Où sont les données ?**

| Lancement | Dossier des données (base et certificat HTTPS) |
|---|---|
| `lancer.sh`, `lancer.bat` ou `java -jar bourse.jar` | `donnees/` à côté de `bourse.jar`, quel que soit le dossier courant |
| Application autonome, Windows | `%LOCALAPPDATA%\Cotalis` |
| Application autonome, Linux | `~/.local/share/cotalis` (ou `$XDG_DATA_HOME/cotalis`) |
| N'importe lequel, avec `-Dcotalis.donnees=…` | le dossier indiqué |

L'application autonome écrit dans le dossier de l'utilisateur, car son dossier
d'installation peut être en lecture seule (par exemple sous `C:\Program Files`).

Réglages possibles avec `-D` (par exemple `java -Dcotalis.web.https=obligatoire -jar bourse.jar`) :

| Propriété | Par défaut | Effet |
|---|---|---|
| `cotalis.web.https` | `oui` | `non` : HTTP seul ; `oui` : HTTP et HTTPS côte à côte ; `obligatoire` : HTTP redirige vers HTTPS |
| `cotalis.web.portHttps` | `8443` | Port de l'interface web en HTTPS |
| `cotalis.session.inactiviteMinutes` | `30` | Inactivité au-delà de laquelle une session client expire |
| `cotalis.evolution.intervalleMs` | `10000` | Intervalle entre deux points de la courbe d'évolution |
| `cotalis.donnees` | voir [Où sont les données ?](#application-autonome) | Dossier de la base et du certificat |

Une fois le jar compilé, `java -jar bourse.jar` fonctionne aussi sans le script.
Des versions en console restent disponibles : `bourse.client.ClientBanque`,
`bourse.client.MoniteurBourse` et `bourse.porteur.GrosPorteur`. Ce dernier lit son mot de
passe au clavier, sans écho, ou dans la variable d'environnement `COTALIS_MOT_DE_PASSE`.

> **Hyprland, Sway, i3…** Avec ces gestionnaires de fenêtres, les fenêtres Java
> s'affichent vides si la variable `_JAVA_AWT_WM_NONREPARENTING=1` n'est pas définie.
> `lancer.sh` et le `Cotalis.sh` de l'application autonome la définissent automatiquement.
>
> **Accents dans la console Windows.** `lancer.bat` passe la console en UTF-8
> (`chcp 65001`) et règle Java en conséquence : les messages du serveur s'affichent
> correctement.

## Accès depuis tous les appareils

<table>
  <tr>
    <td width="20%"><img src="docs/captures/web/mobile-connexion.png" alt="Connexion sur mobile"></td>
    <td width="20%"><img src="docs/captures/web/mobile-portefeuille.png" alt="Portefeuille sur mobile"></td>
    <td width="20%"><img src="docs/captures/web/mobile-marche.png" alt="Marché sur mobile"></td>
    <td width="20%"><img src="docs/captures/web/mobile-ordre.png" alt="Passage d'ordre sur mobile"></td>
    <td width="20%"><img src="docs/captures/web/mobile-direct.png" alt="Salle de marché publique"></td>
  </tr>
</table>

<p align="center"><img src="docs/captures/web/bureau-marche.png" alt="Interface web sur grand écran" width="88%"><br>
<sub>La même interface web sur grand écran : liste des titres, courbe avec réticule et panneau d'ordre.</sub></p>

Il existe deux façons de rejoindre le serveur :

| Appareil | Comment | Ce qui se passe |
|---|---|---|
| **Téléphone, tablette, PC sans Java** | Scanner le QR code de l'accueil, ou ouvrir `http://<adresse-du-serveur>:8080` (ou `https://<adresse-du-serveur>:8443`) | Interface web responsive : portefeuille, évolution, marché, ordres au marché, limités et stop, historique, ouverture de compte. Elle s'installe sur l'écran d'accueil comme une application (manifeste web). |
| **Ordinateur avec Java** | `./lancer.sh` | L'application **trouve le serveur tout seul** par diffusion UDP, sans saisir d'adresse. Le bouton *Rechercher* de l'accueil relance la recherche. |

Les mises à jour arrivent en direct des deux côtés :

- les postes Java les reçoivent par rappel RMI ;
- les navigateurs, par un flux *Server-Sent Events*, alimenté par les mêmes observateurs du marché et des banques.

Un ordre passé depuis un téléphone fait donc bouger, en même temps, la salle de marché
ouverte sur un ordinateur.

**HTTPS.** Au premier démarrage, le serveur crée un certificat auto-signé pour son
adresse (avec l'outil `keytool` du JDK) et le range dans `donnees/`. Il le recrée si
l'adresse change. Le navigateur affiche un avertissement à la première visite, puisque
aucune autorité ne l'a signé. L'empreinte SHA-256 affichée dans le journal du serveur
permet de vérifier, depuis le téléphone, qu'il s'agit bien du bon certificat. Une fois
accepté, mots de passe et jetons de session ne circulent plus en clair sur le Wi-Fi.
Le QR code reste en HTTP (sans avertissement) tant que HTTPS n'est pas `obligatoire`.

**Pare-feu.** Si la machine serveur a un pare-feu, il faut autoriser ces ports :

| Port | Usage |
|---|---|
| `1099/tcp` | Registre et objets RMI du serveur |
| `1100/tcp` | Rappels vers les postes Java (sur chaque poste) |
| `8080/tcp` | Interface web |
| `8443/tcp` | Interface web en HTTPS |
| `4446/udp` | Découverte automatique |

**Linux :**

```bash
sudo ufw allow 1099:1100/tcp && sudo ufw allow 8080/tcp && sudo ufw allow 8443/tcp && sudo ufw allow 4446/udp      # ufw
sudo firewall-cmd --add-port={1099-1100/tcp,8080/tcp,8443/tcp,4446/udp} --permanent && sudo firewall-cmd --reload   # firewalld
```

**Windows :** au premier démarrage du serveur, le pare-feu Windows Defender demande
d'autoriser Java (ou `Cotalis.exe`) : cochez **Réseaux privés** puis *Autoriser*. Le
réseau Wi-Fi doit lui-même être déclaré *privé* (Paramètres → Réseau et Internet →
propriétés du réseau), sinon les autres appareils restent bloqués. Pour créer les règles
à l'avance, dans un PowerShell administrateur :

```powershell
New-NetFirewallRule -DisplayName "Cotalis TCP" -Direction Inbound -Protocol TCP -LocalPort 1099,1100,8080,8443 -Profile Private -Action Allow
New-NetFirewallRule -DisplayName "Cotalis UDP" -Direction Inbound -Protocol UDP -LocalPort 4446 -Profile Private -Action Allow
```

## Stack technique

Cotalis repose d'abord sur le **JDK** : RMI, Swing, le serveur HTTP(S) intégré, JDBC,
la cryptographie et TLS en font partie. Six jars de quatre projets (FlatLaf, JSVG,
H2, QR Code generator) s'y ajoutent, tous embarqués dans `lib/` : il n'y a ni serveur d'application, ni base à installer, ni
étape de compilation côté web, et tout fonctionne sur un réseau local sans Internet.

| En chiffres | |
|---|---|
| Code Java | ≈ 11 400 lignes en 76 fichiers, plus ≈ 1 500 lignes de tests |
| Interface web | ≈ 1 400 lignes de HTML, CSS et JavaScript, sans dépendance |
| Artefacts | `bourse.jar` ≈ 360 Ko, plus 6,4 Mo de bibliothèques dans `lib/` |

### Par couche

| Couche | Technologie | Version | Rôle dans Cotalis |
|---|---|---|---|
| **Langage** | Java (OpenJDK) | 17 LTS | Records pour les objets échangés, `switch` en expression, blocs de texte pour le SQL |
| **Communication entre JVM** | Java RMI (`java.rmi`) | JDK | Contrat typé `BourseService` / `BanqueService`, rappels `ObservateurCours` / `ObservateurCompte` pour le temps réel |
| **Sécurité RMI** | `ObjectInputFilter` (JEP 290) | JDK | Liste blanche des classes désérialisables, limites de taille et de profondeur |
| **Découverte** | UDP broadcast (`DatagramSocket`) | JDK | Les postes trouvent le serveur sans saisir d'adresse |
| **Interface de bureau** | Swing (`java.desktop`) | JDK | Fenêtre unique, écrans, composants dessinés sur mesure (`Graphics2D`) |
| | FlatLaf | 3.8 | Thèmes clair et sombre modernes, styles par composant |
| | FlatLaf Extras + JSVG | 3.8 · 2.2.0 | Icônes SVG recolorées à la volée |
| | Inter (FlatLaf Fonts) | 4.1 | Police de l'interface, en SemiBold pour les montants |
| | Nayuki QR Code generator | 1.8.0 | QR code de l'interface web sur l'accueil |
| **Serveur web** | `com.sun.net.httpserver` (`jdk.httpserver`) | JDK | `HttpServer` et `HttpsServer` : fichiers statiques, API JSON, flux SSE |
| **Interface web** | HTML, CSS, JavaScript natif | — | Une page, routage par `#hash`, graphiques SVG faits main, `EventSource` pour le direct, manifeste d'application web |
| **Base de données** | H2 (embarquée, JDBC) | 2.4.240 | Fichier `donnees/cotalis.mv.db`, mode `AUTO_SERVER` pour l'interroger à chaud |
| **Cryptographie** | JCA / JSSE (`javax.crypto`, `javax.net.ssl`) | JDK | PBKDF2-HMAC-SHA256, `SecureRandom` pour les jetons, TLS pour HTTPS |
| | `keytool` | JDK | Création du certificat auto-signé (clé EC P-256) au premier démarrage |
| **Tests** | JUnit Jupiter | 6.1.3 | 70 tests unitaires et d'intégration |
| | `java.net.http.HttpClient` | JDK | Appels réels à l'API web, en HTTP et en HTTPS |
| **Construction** | `outils/Construire.java` | — | Programme Java unique, lancé sans compilation préalable : bibliothèques (vérifiées par SHA-256), `javac`, `jar` et `jpackage` via l'API `ToolProvider`, sous tous les systèmes |
| | `lancer.sh` · `lancer.bat` | — | Lanceurs de quelques lignes pour Linux/macOS et Windows, mêmes commandes |
| | `jpackage` + `jlink` | JDK | Application autonome avec un Java réduit (≈ 90 Mo, archive ≈ 35 Mo) |
| | Maven + Surefire | 3.6.1 (Surefire) | Tests (`mvn test`) ; inutile pour lancer ou construire |

Modules du JDK utilisés : `java.base`, `java.desktop`, `java.rmi`, `java.sql`,
`jdk.httpserver`, et `java.net.http` pour les tests.

### Dépendances

| Bibliothèque | Fichier | Taille | Licence |
|---|---|---|---|
| [FlatLaf](https://www.formdev.com/flatlaf/) | `lib/flatlaf.jar` | 1,0 Mo | Apache 2.0 |
| FlatLaf Extras | `lib/flatlaf-extras.jar` | 120 Ko | Apache 2.0 |
| [JSVG](https://github.com/weisJ/jsvg) (requis par FlatLaf Extras) | `lib/jsvg.jar` | 780 Ko | MIT |
| [Inter](https://rsms.me/inter/), via FlatLaf Fonts | `lib/flatlaf-fonts-inter.jar` | 1,9 Mo | SIL OFL 1.1 |
| [H2 Database](https://www.h2database.com/) | `lib/h2.jar` | 2,6 Mo | MPL 2.0 / EPL 1.0 |
| [QR Code generator](https://www.nayuki.io/page/qr-code-generator-library) | `lib/qrcodegen.jar` | 37 Ko | MIT |
| [JUnit](https://junit.org/) (tests seulement) | via Maven | — | EPL 2.0 |

Les versions sont fixées dans `pom.xml` et dans `outils/Construire.java`, avec
l'empreinte SHA-256 de chaque jar. Si un jar manque ou a été modifié dans `lib/`, il est
retéléchargé depuis Maven Central et refusé si son empreinte ne correspond pas.
L'interface web ne charge rien depuis l'extérieur : ni CDN, ni police distante, ni
script tiers.

### Pourquoi ces choix

| Choix | Raison | Ce qu'on accepte en échange |
|---|---|---|
| **RMI** plutôt que REST ou gRPC entre postes Java | Un seul contrat Java partagé, des objets typés, des rappels serveur → poste natifs pour le temps réel | Réservé aux clients Java, non chiffré : d'où l'interface web pour les autres appareils et le filtre de désérialisation |
| **Serveur HTTP du JDK** plutôt que Spring ou Jetty | Aucune dépendance, démarre en quelques millisecondes dans la même JVM que le marché, partage directement les objets `Banque` et `Marche` | Routage et JSON écrits à la main (`Json`, `ServeurWeb`) |
| **SSE** plutôt que WebSocket | Le flux ne va que du serveur vers le navigateur ; `EventSource` se reconnecte seul et passe par le serveur HTTP du JDK | Les ordres passent par des requêtes POST classiques |
| **JavaScript natif** plutôt qu'un framework | Pas de compilation, pas de `node_modules`, fonctionne hors ligne, compatible avec une CSP stricte (aucun script en ligne) | Rendu par chaînes de gabarits, à garder simple |
| **H2 embarquée** plutôt que PostgreSQL | Rien à installer, base dans un seul fichier, vrai SQL et transactions, migration du schéma au démarrage | Un seul serveur écrit dans la base (pas de grappe) |
| **FlatLaf** pour Swing | Rendu moderne, thème sombre, SVG, sans quitter Swing ni ajouter JavaFX | Composants avancés (graphiques, donut, KPI) dessinés sur mesure |
| **Certificat auto-signé** pour HTTPS | Fonctionne sur un réseau local sans nom de domaine ni autorité de certification | Avertissement du navigateur à la première visite ; l'empreinte affichée permet de vérifier |

### Prérequis

| Pour | Il faut |
|---|---|
| Utiliser l'application autonome | Rien : Java est inclus |
| Lancer depuis les sources, sous Windows ou Linux | Un **JDK 17 ou plus récent** (`javac`, plus `keytool` pour HTTPS) |
| Créer l'application autonome | Un JDK 17 ou plus récent, de préférence récent (`jpackage`) |
| Lancer les tests | Maven 3 |
| Utiliser l'interface web | N'importe quel navigateur récent (Chrome, Firefox, Safari, Edge, y compris mobiles) |
| Rejoindre le serveur depuis un autre appareil | Le même réseau local, et les ports ouverts (voir [Pare-feu](#accès-depuis-tous-les-appareils)) |

Testé avec OpenJDK 17 et 27 sous Linux, y compris l'application autonome. Le code ne
dépend d'aucune particularité du système : chemins construits avec `java.nio.file`,
textes en UTF-8 explicite, interfaces réseau virtuelles de Windows (Hyper-V, WSL,
VirtualBox…) écartées d'après leur nom affiché, `keytool.exe` trouvé sous Windows,
droits de fichiers POSIX appliqués seulement là où ils existent.

## Architecture

```mermaid
flowchart LR
    subgraph Serveur["JVM serveur"]
        direction TB
        REG[(Registre RMI<br/>:1099)]
        WEB[ServeurWeb<br/>API JSON · SSE<br/>:8080 · HTTPS :8443]
        UDP[Découverte<br/>UDP :4446]
        M[Marche<br/>cotation · exécution · coupons]
        BA[Banque<br/>BanqueAlpha]
        BN[Banque<br/>CreditNord]
        DB[(Base H2<br/>donnees/cotalis.mv.db)]
        BA --> M
        BN --> M
        WEB --> BA
        WEB --> M
        M -. fil d'écriture .-> DB
        BA -. fil d'écriture .-> DB
    end

    C1[Client bancaire Java]:::poste -- "BanqueService<br/>ordres, compte" --> BA
    GP[Gros porteur Java]:::poste -- "BourseService<br/>ordres de bloc" --> M
    SM[Salle de marché Java]:::poste -- "BourseService<br/>abonnement" --> M
    TEL[Téléphone · tablette<br/>navigateur]:::web -- "HTTP<br/>connexion, ordres" --> WEB
    C1 -. "qui sert ?" .-> UDP

    M -. "ObservateurCours<br/>(rappel RMI)" .-> SM
    BA -. "ObservateurCompte<br/>(rappel RMI)" .-> C1
    WEB -. "flux SSE<br/>cours + compte" .-> TEL

    classDef poste fill:#0B1B34,stroke:#2563EB,color:#fff
    classDef web fill:#10B981,stroke:#047857,color:#fff
```

Le flux d'un ordre de gros porteur se déroule ainsi :

1. Le gros porteur envoie son ordre au `Marche`.
2. Le `Titre` exécute l'ordre et son cours bouge.
3. Le `Marche` diffuse les nouveaux cours, et chaque `Banque` revalorise les comptes de ses clients connectés.
4. Les postes Java reçoivent les nouveaux cours et comptes par rappel RMI, les navigateurs par le flux SSE, sans interroger le serveur.
5. Le nouvel état du compte et l'ordre exécuté sont écrits en base par un fil dédié ; l'ordre n'est confirmé au gros porteur qu'une fois l'écriture terminée.
6. Chaque banque vérifie au passage les ordres en attente de ses clients et exécute ceux que le nouveau cours déclenche.

| Paquetage | Rôle |
|---|---|
| `bourse.commun` | Interfaces distantes (`BourseService`, `BanqueService`, observateurs) et objets échangés, des records sérialisables. |
| `bourse.serveur` | Marché, titres, banques, comptes, portefeuilles, persistance H2, et point d'entrée du serveur. |
| `bourse.web` | Serveur HTTP et HTTPS du JDK : fichiers de l'interface web, API JSON, flux en direct (SSE), certificat auto-signé. |
| `bourse.reseau` | Adresse annoncée sur le réseau local, ports, découverte UDP des serveurs, filtre de désérialisation RMI. |
| `bourse.gui` | Interface Swing + FlatLaf : fenêtre unique (`Lanceur`) qui affiche les écrans (`Ecran*`) avec historique de navigation, et une vingtaine de composants animés sur mesure. |
| `bourse.protocole` | Protocole à en-tête : `Requete` (en-tête + corps), `Reponse` (en-tête avec statut + contenu), journal des requêtes. |
| `bourse.espace` | Espace de tuples maison (API de type JavaSpaces : écrire, lire, prendre, notifier, baux) et entrées échangées par les activités. |
| `bourse.porteur` | Gros porteurs : client console ou graphique, activité automatique (`ActiviteGrosPorteur`) et stratégies interchangeables (`strategie/`). |
| `bourse.client` | Clients en console. |

## Exigences du sujet : les trois étapes

Cotalis répond au sujet « Simulation de porteurs en bourse » (projet Java n° 8). Chaque
exigence est reliée ci-dessous au code qui la réalise.

### Étape de base : mode local multi-activités

`./lancer.sh local [durée_s] [période_ms] [clients]` lance `bourse.serveur.SimulationLocale`.
Tout tourne dans une seule JVM, sans registre RMI ni base de données, avec une activité
(un fil) par rôle :

- **les banques** : chaque `Banque` a une file de requêtes et 4 activités qui la vident ;
- **la gestion** : une activité qui liste les comptes à intervalles réguliers, puis ferme ceux qui sont négatifs depuis N jours (`Administration.fermerComptesNegatifs`) ;
- **les clients** : une activité par client, avec quatre comportements. L'investisseur achète et vend. Le dépensier retire trop et finit fermé. Le dormant ne fait rien et reçoit l'alerte d'inactivité. Le généreux fait des virements, y compris vers l'autre banque.

**Toutes les opérations sont des requêtes à en-tête** (`bourse.protocole`). Une requête
est composée de deux parties :

- un `EnTete` : version, type, numéro, émetteur, jeton de session et horodatage ;
- un corps nommé, par exemple `montant` ou `code`.

La banque répond par une `Reponse`. Son `EnTeteReponse` reprend le numéro de la
requête et donne le statut (`OK`, `REFUS`, `SESSION_EXPIREE`, `NON_ENREGISTREE`
ou `ERREUR`), le motif et la durée de traitement. Les méthodes RMI habituelles
(`deposer`, `acheter`…) construisent elles aussi une requête, qui passe par la même file
de la banque. L'administration consulte les 300 dernières requêtes, jeton masqué.

| Opération demandée | Type de requête |
|---|---|
| Ouverture de compte, connexion | `OUVERTURE`, `CONNEXION` |
| Retrait, dépôt | `RETRAIT`, `DEPOT` |
| Virement (même banque ou autre banque) | `VIREMENT` |
| Clôture par le titulaire | `CLOTURE` (mot de passe, titres vendus, solde positif) |
| Consultation avec les 10 dernières opérations | `CONSULTATION`, `DERNIERES_OPERATIONS` |
| Administration : liste des comptes, fermeture des comptes négatifs depuis N jours | `AdministrationService` (mot de passe administrateur) |

### Étape intermédiaire : mode réseau et gestion différenciée

- **Réseau** : le serveur publie les banques, le marché et `Administration` dans le registre RMI. L'interface web offre les mêmes fonctions aux navigateurs.
- **Messages aux clients** (`MessageClient`, poussés en direct et conservés en base) : deux alertes sont prévues.
  - Compte **négatif depuis N jours**.
  - **Liquidités au-dessus d'un seuil sans opération depuis M jours**.

  N, M et le seuil sont modifiables par l'administrateur et enregistrés en base. D'autres messages sont envoyés : virement reçu, virement automatique, règlement à terme, avis gros porteur, ordre exécuté et clôture.
- **Portefeuilles** d'actions, d'obligations et de matières premières : achat, vente, montant (valeur totale) et dernières opérations.
- **Gestion différenciée** (`ProfilGestion`, réglée par chaque client) :
  - un **découvert autorisé**, plafonné par sa banque (5 000 € chez BanqueAlpha, 2 000 € chez CreditNord) ;
  - un **virement automatique** du portefeuille vers le compte. Quand les liquidités passent sous le seuil, la banque vend des titres du portefeuille choisi pour remonter au montant visé.

### Étape avancée : gros porteurs, gestionnaires de valeur et espace de tuples

Les activités se coordonnent par un **espace de tuples maison**, `bourse.espace.EspaceTuples`.
Il reprend le modèle de JavaSpaces, sans dépendre d'un produit Jini ou Apache River
aujourd'hui abandonné :

- un champ public non nul d'un gabarit doit être égal dans l'entrée ; `null` sert de joker ;
- `ecrire`, `lire` et `prendre` existent en version bloquante ou non, ainsi qu'en lot ;
- `notifier` prévient un écouteur des écritures qui correspondent à un gabarit ;
- chaque entrée a un **bail** que l'on peut renouveler ou annuler ;
- l'espace stocke une copie par sérialisation.

L'espace est accessible en RMI : `-Dcotalis.espace.distant=oui` le publie sous le nom
`Espace`.

Un jour de bourse (un « pas ») se déroule ainsi :

```mermaid
sequenceDiagram
    participant H as Horloge
    participant V as Gestionnaire de valeur<br/>(un par titre)
    participant B as Gestionnaire de banque<br/>(un par banque)
    participant G as Gros porteur<br/>(un par robot)
    participant X as Exécuteur d'ordres
    G->>X: OrdreBloc (espace)
    X-->>G: ResultatOrdre + Influence (espace)
    H->>V: Top(pas)
    V->>B: DemandeMiseAJour(banque, titre, pas, valeur de référence)
    B->>B: lit les Influence du pas, met le titre à jour pour tous les clients
    B->>H: CompteRendu(banque, pas)
    H->>H: coupons, enregistrement, diffusion des cours
```

- **Gestionnaires de valeur** : chaque titre a une activité qui calcule sa valeur de référence avec une **fonction paramétrique** lue dans le catalogue (`aleatoire`, `cycle` ou `retour` à la moyenne). Elle envoie ensuite une demande de mise à jour à chaque gestionnaire de banque.
- **Gestionnaires de banque** : ils combinent la valeur de référence et l'effet des gros porteurs (les `Influence` publiées dans l'espace). Ils mettent alors le cours à jour pour tous les clients (la cotation est idempotente : un pas n'est appliqué qu'une fois). Ils règlent aussi les ordres à terme en fin de mois, envoient les alertes et déclenchent les virements automatiques.
- **Gros porteurs automatiques** : une activité par robot, chacun avec une stratégie.
  - Fonds Titan : accumulation / distribution.
  - Momentum Capital : suiveur de tendance.
  - Arbitrage Sud : contrarien.

  Les robots déposent leurs ordres dans l'espace et l'exécuteur du marché les traite. L'administrateur peut les suspendre ; `-Dcotalis.robots=non` les désactive.
- **Graphique des composantes** : pour chaque ligne du portefeuille, le cours jour par jour, avec des marqueurs aux jours où un gros porteur a agi sur le titre (`BanqueService.composantes`).
- **Ordres à terme** : les titres sont livrés le jour de l'ordre, et les espèces sont réglées à la fin du mois simulé (un pas = un jour ouvré à partir du 2 janvier 2026).

### Flexibilité

- **Nouveau titre** : une ligne dans `catalogue.txt`. Le fichier de l'application peut être remplacé par `donnees/catalogue.txt`, sans recompiler.

  ```
  matiere ; CUIV ; Cuivre ; cours=9.20 ; volatilite=0.006 ; liquidite=500000 ; unite=kg ; fonction=cycle(0.05, 120, 0, 0.002)
  ```
- **Nouvelle catégorie d'actifs** : une sous-classe de `Titre` et une fabrique ajoutée à `Catalogue.CATEGORIES`.
- **Nouvelle fonction de valeur** : une implémentation de `FonctionValeur` et un cas dans `Fonctions.lire`.
- **Nouveau comportement de gros porteur** : une classe qui implémente `Strategie` (méthode `decider(Contexte)`) et une ligne `Strategies.enregistrer(...)`. Elle devient alors disponible pour les robots, le poste gros porteur et `GrosPorteur` en console.

### Réglages du serveur

| Propriété | Effet |
|---|---|
| `-Dcotalis.admin.motDePasse=...` | Mot de passe de l'administration. Sans cette propriété, il est tiré au hasard et affiché au démarrage. |
| `-Dcotalis.robots=non` | Pas de gros porteurs automatiques. |
| `-Dcotalis.espace.distant=oui` | Publie l'espace de tuples dans le registre RMI, pour des participants sur d'autres machines (réseau de confiance). |

## Base de données

Le serveur utilise une base **H2 embarquée**, stockée dans `donnees/cotalis.mv.db`. Il
n'y a rien à installer ni à démarrer :

- au premier lancement, la base est créée avec les comptes de démonstration ;
- aux lancements suivants, tout est rechargé : comptes, mots de passe (empreintes), portefeuilles, positions, historique, ordres en attente, gros porteurs, cours, les 300 derniers points de chaque courbe et les points d'évolution de chaque compte ;
- une base créée par une version antérieure (montants en virgule flottante, empreintes SHA-256) est migrée au démarrage : colonnes converties en `DECIMAL(19, 2)`, et chaque ancienne empreinte remplacée par une empreinte PBKDF2 à la prochaine connexion réussie.

```mermaid
erDiagram
    compte ||--o{ portefeuille : possède
    portefeuille ||--o{ ligne_portefeuille : contient
    compte ||--o{ operation_compte : "historique"
    compte ||--o{ ordre : "ordres exécutés"
    compte ||--o{ ordre_attente : "ordres limités et stop"
    compte ||--o{ valeur_historique : "évolution"
    titre ||--o{ cours_historique : "courbe"
    compte {
        bigint id PK
        varchar nature "CLIENT ou GROS_PORTEUR"
        varchar etablissement "banque"
        varchar identifiant
        varbinary sel
        varbinary empreinte "PBKDF2-HMAC-SHA256"
        int iterations
        decimal liquidites "au centime"
    }
    ligne_portefeuille {
        varchar code
        bigint quantite
        double prix_revient
    }
    ordre {
        varchar sens
        bigint quantite
        decimal prix
        decimal frais
        double cours_avant
        double cours_apres
    }
    ordre_attente {
        bigint id
        varchar type "LIMITE ou STOP"
        varchar sens
        bigint quantite
        decimal prix
    }
    titre {
        varchar code PK
        double cours
        double etat_interne "valeur fondamentale ou rendement"
    }
```

Les écritures sont durables sans bloquer les autres clients :

1. L'état du compte est copié sous son verrou.
2. Un fil unique écrit cette copie dans une transaction, dans l'ordre des opérations (`WRITE_DELAY=0` : pas de tampon d'écriture côté H2).
3. Une fois le verrou relâché, l'opération attend que sa copie soit écrite avant d'être confirmée. Un ordre, un dépôt ou une ouverture de compte annoncés comme réussis survivent donc à une coupure de courant juste après.
4. À l'arrêt, les écritures en attente sont terminées avant la fermeture de la base.

On peut interroger la base pendant que le serveur tourne, grâce au mode `AUTO_SERVER` :

```bash
java -cp lib/h2.jar org.h2.tools.Shell -url "jdbc:h2:./donnees/cotalis;AUTO_SERVER=TRUE" -user sa \
     -sql "SELECT c.identifiant, o.sens, o.quantite, o.code, ROUND(o.prix, 2) FROM ordre o JOIN compte c ON c.id = o.compte_id ORDER BY o.id DESC LIMIT 10"
```

## Points techniques

<details open>
<summary><b>Modèle d'impact de marché</b></summary>

Un ordre de `q` titres déplace le cours de `0,2 × q / liquidité`, avec un plafond
de 15 %. Il s'exécute au **prix moyen entre le cours avant et le cours après**, si
bien qu'un gros ordre paie son propre impact.

- L'ordre d'un particulier ne déplace presque rien.
- Une tranche de gros porteur déplace le cours de 1 à 8 %.
- Le contrôle de la provision et le déplacement du cours forment une seule opération atomique : un ordre refusé ne touche jamais au cours.
</details>

<details>
<summary><b>Argent au centime</b></summary>

Liquidités, frais et montants sont des entiers en **centimes** (`long`) côté serveur, et des
`DECIMAL(19, 2)` en base. Le prix d'exécution est arrondi au centime avant le calcul du
montant. Après des milliers d'opérations, le solde reste donc exact au centime, ce que
les `double` ne garantissent pas (0,1 + 0,2 ≠ 0,3).

Les saisies absurdes sont refusées : montant non fini, négatif ou supérieur à 10 M€,
quantité hors de 1 à 100 millions.
</details>

<details>
<summary><b>Ordres à cours limité et stop</b></summary>

| Type | Achat | Vente |
|---|---|---|
| **Limite** | exécuté dès que le prix d'exécution prévu est **au plus** la limite | exécuté dès qu'il est **au moins** la limite |
| **Stop** | déclenché quand le cours **monte** jusqu'au seuil | déclenché quand le cours **baisse** jusqu'au seuil (stop-loss) |

La banque garde les ordres en attente (20 au plus par compte) et les vérifie à chaque
diffusion des cours, sur le fil de diffusion. Un ordre déclenché passe par le même chemin
qu'un ordre au marché : même verrou, mêmes frais, même contrôle de provision. Pour un
ordre limité, la limite est revérifiée sous le verrou du titre : si un autre ordre a
déplacé le cours entre-temps, l'ordre reste en attente. Si les fonds ou les titres
manquent au moment du déclenchement, l'ordre est annulé et une ligne l'explique dans
l'historique. Les ordres en attente sont enregistrés en base et survivent au redémarrage.
</details>

<details>
<summary><b>Actions : marche aléatoire avec rappel</b></summary>

Le cours suit une marche log-normale et revient, à chaque pas, de 3 % de l'écart
vers une valeur fondamentale. Un choc provoqué par un gros porteur se résorbe donc
progressivement, en environ 45 s avec la période par défaut.
</details>

<details>
<summary><b>Obligations : prix actuariel</b></summary>

Pour une obligation, c'est le **rendement exigé** qui fluctue autour d'un taux de
référence. Le prix s'en déduit en actualisant les coupons et le nominal.

Quand un ordre déplace le prix, le nouveau rendement est retrouvé par **dichotomie**,
car la fonction prix → rendement n'a pas de forme fermée. Le prix reste ainsi
cohérent avec le rendement affiché. Un coupon est versé toutes les 60 cotations
(une « année » simulée), au prorata des titres détenus dans tous les portefeuilles.
</details>

<details>
<summary><b>Concurrence</b></summary>

Les ordres arrivent sur des threads RMI concurrents.

- Les verrous sont toujours pris dans le même ordre, **compte puis titre**, ce qui exclut tout interblocage.
- Les notifications partent d'un **thread de diffusion unique**, afin qu'un client lent ou déconnecté ne bloque ni la cotation ni les ordres.
- Un rappel qui échoue désabonne simplement le poste concerné.
- Un test lance 400 ordres sur 16 threads et vérifie que les liquidités ne deviennent jamais négatives et que chaque ordre accepté est comptabilisé une fois.
</details>

<details>
<summary><b>Interface : fluide sans framework</b></summary>

- Le moteur d'animation, `Anim`, repose sur un `javax.swing.Timer` à environ 60 images par seconde, avec des courbes d'accélération (*easing*).
- Les valeurs sont interpolées et les plages des graphiques glissent progressivement.
- Tous les appels réseau passent par `Ui.enFond` : le thread graphique ne bloque jamais.
- Le thème, les icônes SVG recolorées à la volée et la police Inter viennent de FlatLaf.
</details>

<details>
<summary><b>Sécurité</b></summary>

- **Mots de passe** : PBKDF2-HMAC-SHA256, sel aléatoire de 16 octets, 210 000 itérations. Les empreintes plus faibles d'une ancienne version sont renforcées à la connexion suivante. Un identifiant inconnu coûte le même calcul qu'un vrai, pour ne pas révéler par le temps de réponse quels comptes existent.
- **Gros porteurs** : chaque compte a son mot de passe ; le capital initial est borné (100 000 € à 100 M€).
- **Sessions** : jetons aléatoires de 256 bits. Elles expirent après 30 minutes d'inactivité (un poste abonné au direct reste actif) et au bout de 24 heures dans tous les cas. La déconnexion coupe aussi les abonnements du jeton.
- **Tentatives limitées** : après 5 mots de passe faux en 15 minutes, l'identifiant est bloqué 30 s, puis deux fois plus longtemps à chaque récidive (15 minutes au plus). Une même adresse est limitée à 20 échecs, et à 5 ouvertures de compte par tranche de 10 minutes.
- **RMI** : un filtre de désérialisation, installé pour tout le processus, n'accepte que les classes du contrat (`bourse.commun`), les types de base du JDK et la mécanique RMI, avec des limites de taille et de profondeur. Un appareil malveillant du réseau ne peut pas faire instancier une classe arbitraire du classpath (attaque par « gadget »).
- **Web** : en-têtes `Content-Security-Policy` stricte (aucun script en ligne), `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `nosniff`. Chemins hors du dossier web refusés, JSON échappé, session obligatoire pour toute route privée, réponse 401 dès qu'une session expire. HTTPS en option (voir plus haut).
- Aucune vente à découvert n'est possible.
</details>

<details>
<summary><b>Réseau local : RMI au-delà de localhost</b></summary>

RMI inscrit dans chaque souche l'adresse de la machine qui exporte l'objet. Si cette adresse
est `localhost` ou celle d'une interface Docker, les autres appareils ne peuvent pas joindre
l'objet. Cotalis traite le problème des deux côtés :

- **Serveur :** il annonce sa vraie adresse sur le réseau local, choisie parmi les interfaces Wi-Fi ou Ethernet, en écartant les interfaces virtuelles.
- **Poste client :** il annonce l'adresse de l'interface par laquelle il voit le serveur, déterminée par une socket UDP « connectée », sans envoyer de paquet.
- **Ports fixes :** tous les objets du serveur partagent le port du registre, et les rappels des postes utilisent le port 1100. Une règle de pare-feu par port suffit.
</details>

## Tests

```bash
mvn test
```

Il y a **100 tests JUnit**. Ils couvrent :

- l'**espace de tuples** : gabarits et joker, prendre exclusif, copie, attente bloquante, baux (échéance, renouvellement, annulation), notifications ;
- la **gestion des comptes** : protocole à en-tête (numéro, statuts, version, journal sans jeton), consultation des 10 dernières opérations, virements entre banques, découvert, virement automatique, alerte puis fermeture d'un compte débiteur depuis N jours, alerte d'inactivité, règles de l'administration, ordres à terme réglés en fin de mois, clôture, calendrier, catalogue et fonctions paramétriques ;
- la **cotation par l'espace** : horloge, gestionnaires de valeur et de banque, gros porteur automatique dont l'influence est publiée, registre des stratégies ;

- le modèle de prix : impact proportionnel, prix moyen, plafond, prix au centime, refus d'un ordre hors budget sans toucher au cours, prix actuariel, historique ;
- les règles métier : frais et PRU, vente à découvert refusée, provision insuffisante, coupons ;
- l'**argent** : aucune dérive après 2 000 opérations, saisies invalides refusées, achat au centime près, quantités absurdes ;
- les **ordres conditionnels** : achat limité, stop-loss, annulation, déclenchement sans fonds, placements refusés, courbe d'évolution ;
- la **sécurité** : PBKDF2 et migration des anciennes empreintes, robustesse des mots de passe, expiration des sessions (horloge simulée), blocage après 5 échecs puis doublement, comptes de gros porteurs protégés ;
- le **filtre de désérialisation**, en mémoire et lors d'un aller-retour RMI réel (registre, appels, exceptions, rappels) ;
- l'influence d'un gros porteur sur la valeur des portefeuilles de tous les clients, et la concurrence ;
- la **persistance** : redémarrage complet (comptes, portefeuilles, historique, cours, gros porteurs, ordres en attente, évolution, empreintes, profil de gestion, engagements à terme, messages lus ou non, comptes clos, règles), opération confirmée déjà lisible en base, écriture refusée par la base puis rattrapée sans perte ni doublon, migration d'une base de l'ancienne version ;
- l'**API web** : parcours client, virement, profil, ordre à terme, composantes, clôture, administration (connexion, freinage, fermeture d'un compte négatif), sessions et 401, ouverture de compte, flux en direct, en-têtes de sécurité, limitation des tentatives, ordres limités, évolution, **HTTPS** (certificat créé, réutilisé, recréé si l'adresse change ; redirection) ;
- la **navigation** de la fenêtre unique (retours, onglets, étapes inutiles sautées, historique borné) ;
- la **portabilité** : dossier des données sous Windows, Linux et macOS (application autonome ou non), interfaces réseau virtuelles de Windows écartées ;
- la **découverte réseau** par diffusion UDP.

## Structure du projet

```
├── lancer.sh                 lanceur Linux / macOS
├── lancer.bat                lanceur Windows (mêmes commandes)
├── outils/Construire.java    construction multiplateforme : bibliothèques, jar, application autonome
├── pom.xml                   dépendances et tests (Maven)
├── lib/                      FlatLaf, Inter, JSVG, H2, QR code (fournies)
├── src/main/java/bourse/
│   ├── commun/               contrat RMI partagé
│   ├── serveur/              marché, titres, banques, comptes, persistance H2
│   ├── web/                  serveur HTTP : API JSON et flux SSE
│   ├── reseau/               adresse réseau, ports, découverte UDP
│   ├── gui/                  interface Swing : fenêtre unique, écrans, composants
│   ├── protocole/            requêtes et réponses à en-tête
│   ├── espace/               espace de tuples (API JavaSpaces maison) et entrées
│   ├── porteur/              gros porteurs et leurs stratégies
│   └── client/               clients console
├── src/main/resources/
│   └── bourse/web/           interface web (HTML, CSS, JavaScript sans dépendance)
├── donnees/                  base H2 et certificat HTTPS (créés au premier lancement, ignorés par git)
├── src/test/java/            tests JUnit
├── branding/                 kit de marque (SVG + PNG)
├── docs/                     bannière, captures, démos animées
└── dist/                     application autonome et archives (créées par « paquet »)
```

## Identité visuelle

<img src="branding/png/cotalis-icone-128.png" alt="Emblème Cotalis" width="72" align="left" hspace="12">

L'emblème est un carré coupé en diagonale dont la moitié haute a glissé vers le
haut. Il représente le cœur de la simulation : un ordre massif qui **déplace le
cours**. Il est dessiné en aplats, sans dégradé, et reste lisible jusqu'à 16 px.
Le logotype est composé en Inter Display SemiBold.

<br clear="left">

Le dossier [`branding/`](branding/) contient :

- les logos pour fond clair et pour fond sombre, en SVG avec le texte vectorisé ;
- l'emblème seul, en couleur et en blanc ;
- l'icône d'application, avec une variante agrandie pour les petites tailles ;
- les PNG de 16 à 1024 px.

| Couleur | Hex | Usage |
|---|---|---|
| Bleu nuit | `#0B1B34` | Couleur de marque, logotype |
| Vert | `#10B981` | Partie mobile de l'emblème, hausse |
| Bleu | `#2563EB` | Accent de l'interface |
| Rouge | `#DC2626` | Baisse, vente |

L'emblème de l'application change de couleur avec le thème : le bleu nuit
devient blanc en thème sombre.

## Choix et limites

- Les sessions restent en mémoire : après un redémarrage du serveur, il faut se reconnecter. Les données, elles, sont conservées.
- Les ordres en attente sont vérifiés à chaque cotation (toutes les 2 s par défaut) et à chaque ordre d'un gros porteur, pas en continu : un cours qui traverse la limite puis revient entre deux vérifications ne déclenche pas l'ordre.
- La maturité des obligations reste fixe pendant la simulation.
- L'interface web peut passer en HTTPS, mais avec un certificat auto-signé (avertissement du navigateur à la première visite). RMI n'est pas chiffré : les postes Java sont faits pour un réseau local de confiance. Le filtre de désérialisation empêche l'exécution de code à distance, pas l'écoute du trafic. Pour exposer Cotalis sur Internet, il faudrait un vrai certificat et TLS pour RMI.
- Un client ne peut pas lancer deux sessions dans la même application Java (une session par fenêtre, par choix de conception) ; d'autres postes ou l'interface web permettent plusieurs clients simultanés.
- L'espace de tuples est une implémentation maison de l'API JavaSpaces, et non le produit Jini/Apache River : il n'offre ni transactions ni persistance. Les activités qui l'utilisent tolèrent la perte d'une entrée : un pas non traité à temps est coté par le marché lui-même.
- Tous les titres sont fictifs : Nexa Technologies, Énergies Boréales, Delta Aéronautique…

## Auteur

**Victoire SAWADOGO** · [Portfolio](https://www.victoiresawadogo.com) · [LinkedIn](https://www.linkedin.com/in/victoire-sawadogo-679113253/) · [GitHub](https://github.com/seven-v73/)
