# Clover Proxy

Plugin FlameCord de [Clover Games](https://clovergames.fr). Il affiche la description du serveur
dans la liste multijoueur, le texte au survol du nombre de joueurs, et remplace des symboles par des
sprites du jeu.

![Aperçu dans la liste des serveurs](docs/apercu.png)

## Installer

1. Proxy arrêté, déposez `CloverProxy.jar` dans `plugins/`.
2. Démarrez le proxy. Le fichier `plugins/CloverProxy/config.yml` est créé avec la description par défaut.

## Configurer

Le fichier `config.yml` est relu dès qu’il est enregistré, sans commande ni redémarrage.
S’il contient une erreur, la console l’indique et la description précédente reste affichée.

| Clé | Rôle |
|---|---|
| `description` | Les deux lignes sous le nom du serveur |
| `hover` | Les lignes au survol du nombre de joueurs |
| `sprites` | Les symboles à remplacer, avec l’atlas et le sprite du jeu à afficher |

Les textes acceptent les codes `&a` ou `&l`, les couleurs `&#rrggbb` et les dégradés
`%gradient#55FF55#FFC21A%texte%gradient%`. Une ligne fait 270 pixels de large : pour la centrer,
ajoutez des espaces au début, chacun en vaut 4.

```yaml
sprites:
  "❄":
    atlas: "minecraft:items"
    sprite: "minecraft:item/snowball"
```

Les sprites s’affichent à partir de Minecraft 1.21.9. Les versions plus anciennes voient le symbole
d’origine. Pour une icône animée, essayez l’atlas `minecraft:gui` avec `minecraft:icon/trial_available`.

## Maintenance

La commande `/maintenance` ferme tout le réseau ou un seul serveur. La permission `clover.maintenance`
donne accès à la commande, `clover.maintenance.bypass` laisse entrer pendant une maintenance.

| Commande | Effet |
|---|---|
| `/maintenance` | Affiche l’état du réseau et des serveurs |
| `/maintenance on` ou `off` | Ferme ou rouvre tout le réseau, les joueurs déjà connectés restent en ligne |
| `/maintenance on <serveur>` ou `off <serveur>` | Ferme ou rouvre un serveur, ses joueurs partent sur le serveur de secours |
| `/maintenance add <pseudo>` ou `remove <pseudo>` | Ajoute un joueur connecté à la liste blanche, ou l’en retire |
| `/maintenance list` | Affiche la liste blanche |

Les sous-commandes, les serveurs et les pseudos se complètent avec la touche Tab.

L’état est enregistré dans `plugins/CloverProxy/maintenance.yml` et survit aux redémarrages. Les textes
de maintenance et le serveur de secours se règlent dans la section `maintenance` de `config.yml`.

La liste des serveurs fermés part aussi sur le canal `clover:maintenance`, à chaque changement et à
chaque changement de serveur d’un joueur. Le plugin des serveurs de jeu s’en sert pour griser l’icône
du mode dans le menu de navigation.

## Compiler

Utilisez Java 21 ou plus. Le plugin se compile contre l’API fournie avec FlameCord : copiez le
`FlameCord.jar` du proxy dans `lib/FlameCord.jar`, puis lancez le script.

| Système | Commande |
|---|---|
| Linux, macOS | `sh build.sh` |
| Windows (Git Bash) | `CP_SEP=';' sh build.sh` |

Le script vérifie les couleurs, les dégradés et les sprites avant de produire `build/CloverProxy.jar`.
