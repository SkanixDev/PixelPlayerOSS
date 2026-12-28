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

## Questions ouvertes
- Clé API Claude pour le curateur, et quel plafond mensuel ?
- Spotify : toutes les playlists, ou une sélection ?
- Refonte : garder les couleurs tirées du fond d'écran Android, ou un thème fixe ?
