# Spécifications du fork

Ordre de réalisation : radio → sync Spotify → playlists dynamiques → refonte graphique.
La home se construit pendant la refonte, pour ne pas la dessiner deux fois.

## Architecture

```
Spotify ──> [spotify-sync]  ┐
ListenBrainz ──> [curator]  ├─> octo-fiesta ──> Navidrome ──> app, autres clients
                            ┘         └─> Deezer
```

Règle : ce qui doit tourner sans le téléphone vit sur le Pi et produit des playlists Navidrome.
Ce qui réagit à un geste (radio, home) vit dans l'app.

Contraintes du Pi 4 : 2 Go de RAM (environ 1,3 Go libres), 4 cœurs ARM, 268 Go libres,
environ 1 500 titres (4,5 Go) au 28/12/2026.

---

## 1. Radio d'un titre

**But.** Depuis n'importe quel titre, lancer une écoute sans fin de titres proches.

**Parcours.** Menu d'un titre → « Lancer la radio ». Une page « Radio · <titre> » s'ouvre, comme
une playlist : pochette, « Lecture », « Aléatoire » et la liste des titres. La lecture en cours ne
change que si l'on lance la radio depuis cette page.

**Règles**
- Source : `getSimilarSongs2` du serveur. octo-fiesta renvoie aussi des titres absents de la
  bibliothèque.
- Lot de 25 ; un nouveau lot quand il reste 5 titres ou moins, à partir du dernier de la file.
- Un même enregistrement (éditions radio, remasters) n'apparaît qu'une fois.
- La recharge est faite par le service de lecture : elle marche écran éteint et app fermée.
- Lancer autre chose arrête la radio.
- Un titre local est recherché sur le serveur par titre et artiste pour servir de graine.
- Chaque titre externe est téléchargé sur le Pi quand son tour arrive.

**Critères d'acceptation**
- La radio d'un titre connu donne au moins 10 titres.
- Après 30 titres la musique continue.
- Aucun doublon dans la file.
- Sans serveur ou sans résultat : un message, la lecture en cours n'est pas touchée.

**Hors périmètre (v1)** : radio hors ligne, radio d'artiste ou d'album, bouton dans le lecteur
plein écran, réglage « bibliothèque seulement ».

---

## 2. Synchronisation Spotify

**But.** Les playlists Spotify apparaissent et restent à jour dans l'app.

**Où.** Service `spotify-sync` dans le compose du Pi, à côté de `listenbrainz-sync`.

**Code.** `tools/spotify-sync/`. L'autorisation Spotify expire tous les 180 jours : il faut alors
relancer `auth.mjs`.

**Prérequis.** Compte Premium (confirmé). Une application créée sur le tableau de bord
développeur Spotify, et une connexion OAuth faite une fois (PKCE, jeton de rafraîchissement
conservé sur le Pi).

**Périmètre** : playlists possédées ou co-éditées, et « Titres likés ». Les playlists suivies
mais créées par d'autres (dont celles de Spotify) ne sont pas lisibles par l'API en mode
développement ; à vérifier au premier essai.

**Cycle** (toutes les heures)
1. Lire les playlists ; ignorer celles dont le `snapshot_id` n'a pas changé.
2. Pour chaque nouveau titre : correspondance par ISRC si possible, sinon titre + artiste +
   durée (écart maximal 5 s). La table `spotify id → navidrome id` est mémorisée.
3. Titre absent : le faire télécharger par octo-fiesta, attendre le scan.
4. Écrire la playlist Navidrome, dans le même ordre.

**Règles**
- Sens unique : Spotify fait foi. Les playlists synchronisées portent le préfixe « ♫ ».
- Un titre retiré de Spotify est retiré de la playlist ; le fichier reste sur le Pi.
- Une playlist supprimée côté Spotify n'est pas supprimée automatiquement.
- Téléchargements limités (un à la fois, pause entre deux) pour ménager le Pi et le compte Deezer.
- Rapport des titres introuvables ou douteux, avec correction manuelle par fichier de
  correspondances.
- « Titres likés » → étoiles Navidrome, en plus d'une playlist.

**Côté app** : rafraîchir les playlists (sans resync complète) à l'ouverture de la
bibliothèque ; aujourd'hui elles peuvent avoir 24 h de retard.

**Critères d'acceptation** : un ajout dans Spotify est visible dans l'app en moins d'une heure
(hors file de téléchargement initiale) ; relancer la sync ne crée ni doublon ni nouveau
téléchargement.

---

## 3. Playlists dynamiques

**Où.** Service `curator` sur le Pi ; il écrit des playlists Navidrome préfixées « ✦ ».

| Playlist | Rythme | Contenu |
| --- | --- | --- |
| Daily Mix 1 à 3 | chaque nuit | 30 titres par famille d'écoute, ~80 % connus, ~20 % nouveaux |
| Découverte de la semaine | lundi | 30 titres jamais écoutés |
| Sport | chaque semaine | 45 min d'énergie haute, montée puis retour au calme |
| À la demande | manuel (v2) | une phrase : « soirée calme années 80 » |

### Rôle de l'IA
- **Curateur (LLM, API Claude).** Reçoit l'historique ListenBrainz et la liste des titres
  (artiste, titre, genre, année, BPM, énergie). Compose les playlists, les nomme, et propose des
  titres hors bibliothèque, résolus ensuite par octo-fiesta. Un titre introuvable est ignoré :
  rien n'est inventé dans la playlist.
- **Analyse audio.** Un script calcule BPM et énergie à partir des fichiers du Pi, ce qui
  comble l'absence de BPM en streaming pour tout titre téléchargé.
  [AudioMuse-AI](https://github.com/NeptuneHub/AudioMuse-AI/blob/main/docs/HARDWARE.md) ferait
  plus, mais demande 8 Go de RAM.
- **Sans clé API** : repli sur des règles (genres, historique, recommandations ListenBrainz).

**Coût.** Une clé API Claude, facturée à l'usage et séparée d'un abonnement Claude. Montant à
mesurer au premier essai ; plafond mensuel à fixer.

**Vie privée.** L'historique et la liste des titres sont envoyés à l'API.

**Critères d'acceptation** : playlists présentes chaque matin ; pas de titre répété d'un jour à
l'autre dans un même mix sur 7 jours (hors favoris) ; une panne garde la version précédente.

---

## 4. Refonte graphique et nouvelle home

**Problème.** L'interface actuelle est jugée trop lourde.

**Principes**
- La pochette apporte la couleur ; le reste est neutre et sombre.
- Moins de conteneurs colorés, de cartes imbriquées et de gros arrondis.
- Listes plus denses, typographie plus petite, une seule action principale par écran.
- Animations courtes et discrètes.
- Ergonomie conservée : 3 onglets, mini-lecteur, gestes actuels.

**Home**
1. Salutation selon l'heure, accès aux réglages.
2. Grille 2×3 d'accès rapide (dernières playlists et albums).
3. « Fait pour vous » : Daily Mix, Découverte, Sport.
4. « Écoutés récemment ».
5. « Vos playlists ».
6. Albums et artistes à redécouvrir.

Disparaissent de la home : le collage de 400 dp et la carte statistiques (les statistiques
restent accessibles ailleurs).

**Méthode.** Maquettes de la home, du menu d'un titre et du lecteur validées avant le code.
Puis jetons communs (espacements, formes, couleurs) et passage écran par écran.

**À préciser** : captures des écrans qui gênent, et une ou deux apps dont le style plaît.

---

## 5. Connect et jams

**Statut** : à discuter, rien n'est codé. Vérifié le 29/12/2026 dans le code et les docs, sans
essai réel. Sa place dans l'ordre de réalisation reste à choisir.

**But.** Voir et contrôler la lecture d'un appareil depuis un autre (PixelPlayer, Feishin),
transférer la lecture, puis écouter à plusieurs.

### Ce qui existe

| Brique | Permet | Ne permet pas |
| --- | --- | --- |
| Navidrome 0.66 : `savePlayQueue` / `getPlayQueue` | une file et sa position, partagées par compte | prévenir les autres appareils ; garder les titres externes (écartés à la relecture) |
| Navidrome : `getNowPlaying` + `reportPlayback` | voir qui joue quoi, à quelle position | commander un appareil |
| Navidrome : jukebox, plugins | jouer sur la sortie audio du Pi | servir de relais entre clients |
| PixelPlayer | envoie déjà `reportPlayback` (toutes les 30 s en lecture) | n'utilise pas la file du serveur ; pas de liaison entre appareils |
| Feishin de bureau : télécommande (port 4333, WebSocket + mot de passe) | lecture, pause, suivant, position, volume, file | désactivée par défaut ; absente de la version web ; pas de sélecteur d'appareils |
| Feishin : sauvegarde automatique de la file | envoie la file au serveur | la reprendre seul (« Restaurer » est manuel) |
| octo-fiesta | relaie file et `getNowPlaying` à Navidrome | rien de propre à Connect |

Aucune extension OpenSubsonic ne couvre la télécommande. Projets proches :
[listen-together](https://github.com/alsoGAMER/listen-together) et
[navidrome-jam](https://github.com/zhiganov/navidrome-jam) (serveurs de salons, non intégrés à
Feishin ni à PixelPlayer), Orbit dans [Psysonic](https://github.com/Psysonic/psysonic).
Feishin a une demande ouverte de reprise entre appareils
([#2548](https://github.com/jeffvli/feishin/issues/2548)).

### Options

| Option | Résultat | À modifier | Effort |
| --- | --- | --- | --- |
| A. Reprise seule | « Reprendre ici », sans télécommande, titres de la bibliothèque seulement | PixelPlayer | petit |
| B. PixelPlayer télécommande Feishin | téléphone → PC uniquement | PixelPlayer | petit à moyen |
| C. Relais sur le Pi (recommandé) | appareils visibles, contrôle, transfert, puis jams | service `connect`, PixelPlayer, adaptateur Feishin | gros |
| D. C + fork de Feishin | idem, avec sélecteur d'appareils sur le PC | en plus : un fork à maintenir | très gros |

### Recommandation : C, par étapes, sans fork au départ

1. **Relais `connect`** dans le compose du Pi, derrière `octo-proxy` : liste des appareils d'un
   compte, état de lecture, commandes, file (identifiants de titres, externes compris).
   Authentification par le compte Navidrome.
2. **PixelPlayer** s'y connecte depuis le service de lecture : sélecteur d'appareils, contrôle à
   distance, transfert.
3. **Feishin sans modification** : un adaptateur relie sa télécommande au relais. À tester : le
   transfert d'une file longue, car la télécommande n'ajoute qu'un titre par commande.
4. **Contrôle depuis le PC** : une page web servie par le relais ; fork de Feishin seulement si
   elle ne suffit pas.
5. **Jams** : des salons dans le même relais. L'hôte commande, chaque appareil lit son propre
   flux et se recale.

### Jam invité par QR code

L'hôte affiche un QR code ; l'ami ouvre une page web (iPhone ou Android), cherche un titre et
l'ajoute à la file. Ni application ni compte.

- La musique sort de l'appareil de l'hôte ; l'invité voit la file et propose la suite.
- Le relais donne à l'invité un jeton limité au salon, expiré à la fin du jam. L'invité n'a
  jamais accès au compte Navidrome.
- Sur le Wi-Fi de la maison : rien à exposer. Ailleurs : publier la seule page invité (par
  exemple avec Tailscale Funnel).
- Limiter les ajouts par invité : un titre externe déclenche un téléchargement sur le Pi.

### Amis sur iPhone

PixelPlayer reste Android. Pour écouter la bibliothèque, un client Subsonic iOS suffit (par
exemple Amperfy ou Arpeggi, non testés ici) avec un compte Navidrome par ami et un accès au Pi.
Ces clients n'apparaîtront pas comme appareils Connect.

### Limites à accepter

- Un téléphone dont l'app est fermée et sans lecture n'est pas joignable (Android), sauf
  service permanent avec notification.
- Le PC n'est visible que si Feishin est ouvert.
- Jams à distance avec lecture sur plusieurs appareils : les invités ont besoin d'un compte Navidrome et d'un accès au Pi (Tailscale
  ou exposition publique).
- En jam, quelques centaines de millisecondes d'écart sont normales : pas de multiroom
  synchrone dans la même pièce.

---

## Questions ouvertes
- Clé API Claude pour le curateur, et quel plafond mensuel ?
- Spotify : toutes les playlists, ou une sélection ?
- Refonte : garder les couleurs tirées du fond d'écran Android, ou un thème fixe ?
- Connect : le contrôle depuis le PC est-il nécessaire dès le début ? Jams : avec qui, et depuis où ?
