<p align="center">
  <img src="docs/banniere.png" alt="Cotalis : simulation boursière distribuée" width="100%">
</p>

<p align="center">
  <img alt="Java 17" src="https://img.shields.io/badge/Java-17-2563EB?logo=openjdk&logoColor=white">
  <img alt="Java RMI" src="https://img.shields.io/badge/R%C3%A9seau-Java%20RMI-2563EB">
  <img alt="Swing et FlatLaf" src="https://img.shields.io/badge/UI-Swing%20%2B%20FlatLaf-2563EB">
  <img alt="Web et mobile" src="https://img.shields.io/badge/Web-mobile%20%2B%20SSE-2563EB">
  <img alt="Base H2" src="https://img.shields.io/badge/Base-H2-0B1B34">
  <img alt="JUnit 6" src="https://img.shields.io/badge/Tests-JUnit%206-10B981?logo=junit5&logoColor=white">
  <img alt="Maven" src="https://img.shields.io/badge/Build-Maven%20%7C%20javac-64748B?logo=apachemaven&logoColor=white">
</p>

**Cotalis** simule un marché d'actions et d'obligations partagé entre plusieurs
machines.

- Des **banques** gèrent les portefeuilles de leurs **clients**, et ceux-ci passent leurs ordres à distance.
- Des **gros porteurs** passent des ordres massifs qui déplacent les cours.
- Chaque mouvement est poussé en temps réel à tous les postes connectés. La valeur des portefeuilles de chaque client évolue donc sous ses yeux.
- **Tous les appareils du réseau local** peuvent se connecter : les ordinateurs avec l'application Java (RMI), et les téléphones, tablettes ou PC sans Java avec une interface web adaptée au mobile.
- Comptes, portefeuilles, ordres et cours sont enregistrés dans une **base de données H2**. Tout est retrouvé au redémarrage du serveur.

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
- [Accès depuis tous les appareils](#accès-depuis-tous-les-appareils)
- [Architecture](#architecture)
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
| **Client bancaire** | Se connecter à sa banque et suivre un tableau de bord en direct : valeur totale, liquidités, plus-values latentes et répartition. Gérer plusieurs portefeuilles (par exemple Principal et PEA), acheter et vendre avec un récapitulatif des frais, déposer et retirer des fonds, consulter l'historique des opérations. |
| **Gros porteur** | Passer des ordres de bloc dont l'impact est visible immédiatement chez tous les clients. Activer une stratégie automatique : accumulation, conservation puis distribution. Suivre un journal coloré des exécutions. |
| **Salle de marché** | Voir un bandeau défilant, une carte des titres teintée selon leur variation et un graphique détaillé avec réticule au survol. |
| **Navigateur / mobile** | Se connecter ou **ouvrir un compte** depuis un téléphone, suivre son portefeuille en direct, passer des ordres depuis une feuille glissante, consulter l'historique. La salle de marché est consultable sans compte. |
| **Serveur** | Coter les titres périodiquement, exécuter les ordres, verser les coupons et diffuser les cours et les comptes aux abonnés. Enregistrer chaque changement en base, et s'annoncer sur le réseau local. |

Quelques détails de l'interface :

- **Une seule fenêtre.** La barre latérale, l'en-tête et le bandeau des cours restent les mêmes sur tous les écrans (Accueil, Espace client, Gros porteur, Salle de marché). Rien ne s'ouvre dans une autre fenêtre : connexion, dépôts, retraits et nouveaux portefeuilles se font sur place.
- **Navigation avec retour.** Le bouton ← de l'en-tête (ou Alt+←) revient à l'écran ou à l'onglet précédent. Une session client ou un poste de gros porteur reste ouvert quand on change d'écran, signalé par une pastille dans la barre latérale.
- **Serveur injoignable ?** L'écran l'indique sur place, avec « Réessayer » et « Aller à l'accueil ».

- Toutes les valeurs s'animent quand elles changent, et les cellules des tableaux clignotent en vert ou en rouge.
- La bascule entre thème clair et sombre se fait en fondu, et le choix est mémorisé.
- Les notifications apparaissent sous forme de toasts.
- Animations, transitions et composants (carte de KPI, donut, sparkline, interrupteur…) sont dessinés sur mesure, à environ 60 images par seconde.

## Captures d'écran

<table>
  <tr>
    <td width="50%"><img src="docs/captures/client-tableau-de-bord.png" alt="Tableau de bord du client"><br><sub><b>Espace client</b> : KPI animés, positions, répartition, panneau d'ordres permanent</sub></td>
    <td width="50%"><img src="docs/captures/client-marche.png" alt="Page Marché du client"><br><sub><b>Marché</b> : cotations, tendances, graphique, notification d'exécution</sub></td>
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

**Prérequis :** un JDK 17 ou plus récent. Les bibliothèques (FlatLaf, Inter, JSVG,
H2, QR code) sont dans `lib/`, et le script les télécharge avec Maven si elles manquent.

```bash
./lancer.sh
```

Ce script unique compile le projet si besoin (dans `bourse.jar`) puis ouvre l'application.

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

### Autres modes

```bash
./lancer.sh serveur                          # serveur seul, sans interface (adresse détectée)
./lancer.sh --distant 192.168.1.10 1099      # poste relié à un serveur précis
./lancer.sh reinitialiser                    # efface la base : données de démo recréées
```

Une fois le jar compilé, `java -jar bourse.jar` fonctionne aussi sans le script.
Des versions en console restent disponibles : `bourse.client.ClientBanque`,
`bourse.client.MoniteurBourse` et `bourse.porteur.GrosPorteur`.

> **Hyprland, Sway, i3…** Avec ces gestionnaires de fenêtres, les fenêtres Java
> s'affichent vides si la variable `_JAVA_AWT_WM_NONREPARENTING=1` n'est pas définie.
> `lancer.sh` la définit automatiquement.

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
| **Téléphone, tablette, PC sans Java** | Scanner le QR code de l'accueil, ou ouvrir `http://<adresse-du-serveur>:8080` | Interface web responsive : portefeuille, marché, ordres, historique, ouverture de compte. Elle s'installe sur l'écran d'accueil comme une application (manifeste web). |
| **Ordinateur avec Java** | `./lancer.sh` | L'application **trouve le serveur tout seul** par diffusion UDP, sans saisir d'adresse. Le bouton *Rechercher* de l'accueil relance la recherche. |

Les mises à jour arrivent en direct des deux côtés :

- les postes Java les reçoivent par rappel RMI ;
- les navigateurs, par un flux *Server-Sent Events*, alimenté par les mêmes observateurs du marché et des banques.

Un ordre passé depuis un téléphone fait donc bouger, en même temps, la salle de marché
ouverte sur un ordinateur.

**Pare-feu.** Si la machine serveur a un pare-feu, il faut autoriser ces ports :

| Port | Usage |
|---|---|
| `1099/tcp` | Registre et objets RMI du serveur |
| `1100/tcp` | Rappels vers les postes Java (sur chaque poste) |
| `8080/tcp` | Interface web |
| `4446/udp` | Découverte automatique |

```bash
sudo ufw allow 1099:1100/tcp && sudo ufw allow 8080/tcp && sudo ufw allow 4446/udp      # ufw
sudo firewall-cmd --add-port={1099-1100/tcp,8080/tcp,4446/udp} --permanent && sudo firewall-cmd --reload   # firewalld
```

## Architecture

```mermaid
flowchart LR
    subgraph Serveur["JVM serveur"]
        direction TB
        REG[(Registre RMI<br/>:1099)]
        WEB[ServeurWeb<br/>API JSON · SSE<br/>:8080]
        UDP[Découverte<br/>UDP :4446]
        M[Marche<br/>cotation · exécution · coupons]
        BA[Banque<br/>BanqueAlpha]
        BN[Banque<br/>CreditNord]
        DB[(Base H2<br/>donnees/cotalis.mv.db)]
        BA --> M
        BN --> M
        WEB --> BA
        WEB --> M
        M -. écritures asynchrones .-> DB
        BA -. écritures asynchrones .-> DB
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
5. Le nouvel état du compte et l'ordre exécuté sont écrits en base par un fil dédié.

| Paquetage | Rôle |
|---|---|
| `bourse.commun` | Interfaces distantes (`BourseService`, `BanqueService`, observateurs) et objets échangés, des records sérialisables. |
| `bourse.serveur` | Marché, titres, banques, comptes, portefeuilles, persistance H2, et point d'entrée du serveur. |
| `bourse.web` | Serveur HTTP du JDK : fichiers de l'interface web, API JSON, flux en direct (SSE). |
| `bourse.reseau` | Adresse annoncée sur le réseau local, ports, découverte UDP des serveurs. |
| `bourse.gui` | Interface Swing + FlatLaf : fenêtre unique (`Lanceur`) qui affiche les écrans (`Ecran*`) avec historique de navigation, et une vingtaine de composants animés sur mesure. |
| `bourse.porteur` | Stratégie du gros porteur, utilisable en console ou depuis l'interface. |
| `bourse.client` | Clients en console. |

## Base de données

Le serveur utilise une base **H2 embarquée**, stockée dans `donnees/cotalis.mv.db`. Il
n'y a rien à installer ni à démarrer :

- au premier lancement, la base est créée avec les comptes de démonstration ;
- aux lancements suivants, tout est rechargé : comptes, mots de passe (empreintes), portefeuilles, positions, historique, gros porteurs, cours, et les 300 derniers points de chaque courbe.

```mermaid
erDiagram
    compte ||--o{ portefeuille : possède
    portefeuille ||--o{ ligne_portefeuille : contient
    compte ||--o{ operation_compte : "historique"
    compte ||--o{ ordre : "ordres exécutés"
    titre ||--o{ cours_historique : "courbe"
    compte {
        bigint id PK
        varchar nature "CLIENT ou GROS_PORTEUR"
        varchar etablissement "banque"
        varchar identifiant
        varbinary sel
        varbinary empreinte "SHA-256 salé"
        double liquidites
    }
    ligne_portefeuille {
        varchar code
        bigint quantite
        double prix_revient
    }
    ordre {
        varchar sens
        bigint quantite
        double prix
        double frais
        double cours_avant
        double cours_apres
    }
    titre {
        varchar code PK
        double cours
        double etat_interne "valeur fondamentale ou rendement"
    }
```

Les écritures ne ralentissent jamais un ordre :

1. L'état du compte est copié sous son verrou.
2. Un fil unique écrit cette copie dans une transaction, dans l'ordre des opérations.
3. À l'arrêt, les écritures en attente sont terminées avant la fermeture de la base.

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

- Les mots de passe sont salés et hachés en SHA-256.
- Les sessions passent par des jetons aléatoires.
- Aucune vente à découvert n'est possible.
- L'API web n'expose que les routes prévues : chemins hors du dossier web refusés, JSON échappé, et une session obligatoire pour toute route privée.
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

Il y a **26 tests JUnit**. Ils couvrent :

- le modèle de prix : impact proportionnel, prix moyen, plafond, refus d'un ordre hors budget, prix actuariel, historique ;
- les règles métier : frais et PRU, vente à découvert refusée, provision insuffisante, coupons ;
- la connexion ;
- l'influence d'un gros porteur sur la valeur des portefeuilles de tous les clients ;
- la concurrence ;
- la **persistance** : un redémarrage complet retrouve comptes, portefeuilles, positions, historique, cours, gros porteurs et mots de passe ; les ouvertures de compte sont enregistrées ; chaque ordre est journalisé ;
- l'**API web** : parcours client complet, sessions et refus, ouverture de compte, flux en direct ;
- la **découverte réseau** par diffusion UDP.

## Structure du projet

```
├── lancer.sh                 lanceur unique (compilation + exécution)
├── pom.xml                   dépendances et tests (Maven)
├── lib/                      FlatLaf, Inter, JSVG, H2, QR code (fournies)
├── src/main/java/bourse/
│   ├── commun/               contrat RMI partagé
│   ├── serveur/              marché, titres, banques, comptes, persistance H2
│   ├── web/                  serveur HTTP : API JSON et flux SSE
│   ├── reseau/               adresse réseau, ports, découverte UDP
│   ├── gui/                  interface Swing : fenêtre unique, écrans, composants
│   ├── porteur/              gros porteur
│   └── client/               clients console
├── src/main/resources/
│   └── bourse/web/           interface web (HTML, CSS, JavaScript sans dépendance)
├── donnees/                  base H2 (créée au premier lancement, ignorée par git)
├── src/test/java/            tests JUnit
├── branding/                 kit de marque (SVG + PNG)
└── docs/                     bannière, captures, démos animées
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
- La maturité des obligations reste fixe pendant la simulation.
- Ni RMI ni HTTP ne sont chiffrés. Le projet est conçu pour un réseau local de confiance ou un contexte pédagogique. Pour l'exposer au-delà, il faudrait un proxy HTTPS et TLS pour RMI.
- Tous les titres sont fictifs : Nexa Technologies, Énergies Boréales, Delta Aéronautique…

## Auteur

**Victoire SAWADOGO** · [Portfolio](https://www.victoiresawadogo.com) · [LinkedIn](https://www.linkedin.com/in/victoire-sawadogo-679113253/) · [GitHub](https://github.com/seven-v73/)
