# Citizen Musique

Harpe royale pour le serveur RP Citizen (NeoForge 21.1.215 / Minecraft 1.21.1, Java 21).
On colle un lien, et tous les joueurs autour entendent la même musique au même moment.

## La harpe

- Meuble de deux blocs de haut, posé au sol, orientable sur 4 directions, avec collisions par volumes.
- Fabrication : 3 lingots d'or, 1 ficelle, 1 émeraude, 4 bûches de chêne noir. Ou `/give @s citizenmusique:harpe`.
- Les cordes vibrent et des notes s'envolent pendant la lecture.

## Jouer de la musique

Clic droit sur la harpe. La liste **Musiques du royaume** montre les MP3 déposés sur le site (citizenrp.fr/staff/musique/) :
un clic les ajoute, et le champ du haut filtre la liste. C'est la source la plus fiable.

On peut aussi coller :

- le lien donné par le site (bouton **Copier le lien**), utilisable aussitôt, sans redémarrage ;

- un lien **YouTube** (vidéo ou playlist) ;
- un lien **Spotify** ou **Deezer** (titre, album ou playlist) ;
- ou simplement le nom d'une chanson.

Spotify et Deezer protègent leur son : le mod lit le titre et l'artiste du lien, puis joue le même morceau depuis YouTube.
Le pupitre gère la file d'attente, la pause, la boucle, le volume de la harpe et le volume personnel (0 % = rien n'est téléchargé).
Le bouton **Verrou** réserve la harpe à celui qui l'a posée et au staff.

## Commandes (staff, niveau 2)

| Commande | Effet |
|---|---|
| `/musique liste [rayon]` | Harpes proches et morceau en cours |
| `/musique arreter [rayon]` | Coupe les harpes proches |

## Réglages

`config/citizenmusique-server.toml` : `site` (adresse du site des musiques), `rayon` (32 blocs), `file_max` (30), `duree_max_minutes` (15), `reserve_staff` (non).

## Fonctionnement

- Le serveur ne transporte aucun son : il tient la file et l'horloge. Aucun port à ouvrir.
- Chaque joueur lit le morceau avec sa propre connexion. Seul un identifiant circule, jamais une adresse libre.
- À installer sur le serveur **et** chez les joueurs.
- Un morceau refusé chez au moins la moitié des joueurs présents est passé automatiquement.
- La lecture YouTube n'est pas officielle : elle peut être refusée à tout moment. L'erreur complète est dans le journal du joueur. Sinon : si YouTube change et que tout se coupe, augmenter `youtube_version` dans `gradle.properties` et recompiler.

## Modèle 3D

- `modele/harpe.bbmodel` : projet Blockbench ; `modele/harpe.obj` : export standard ; `modele/textures/` : textures séparées.
- `outils/harpe.py` régénère le modèle, les textures et la position des cordes.
