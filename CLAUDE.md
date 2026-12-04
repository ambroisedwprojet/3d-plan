# Plan 3D — guide pour Claude Code

Application Android (Kotlin) pour la **Galaxy Tab S10+** d'Ambroise : scanner une pièce, dessiner des plans 2D au S Pen,
les voir en 3D, aménager (meubles, extérieur, piscine), s'inspirer de Pinterest, tester l'acoustique, concevoir un home
cinéma, générer une maison à partir d'un texte et la visiter en mode cinéma. Fonctions détaillées : `README.md`.

## Façon de travailler avec Ambroise

- **Toujours répondre en français.** Textes de l'appli en français soigné (« guillemets », m², accents, emojis dans les boutons).
- Quand il dit « propose des idées avant de coder », proposer d'abord (liste courte et concrète), coder seulement après son accord.
  Sinon, coder directement.
- Une livraison = un APK installable sur la tablette (voir « Livrer »). Il ne lit pas le code : lui dire ce qui change
  pour lui, comment s'en servir, et les limites honnêtes (ce qui n'a pas été essayé sur la tablette).
- Ne jamais entraîner de modèle sur des images Pexels (leurs conditions l'interdisent).

## Règles absolues

- **Jamais de clé de signature dans le dépôt** (dépôt public). `app/*.jks` est ignoré ; la vraie clé vient du secret
  GitHub `KEYSTORE_B64`. Ne pas afficher ni copier ce secret.
- Chaque APK livré doit être signé avec la clé dont l'empreinte commence par **`8af5471a97d90195`**, sinon la tablette
  refuse la mise à jour : `python tools/verify_apk.py Plan3D-NN.apk`.
- Messages de commit en français, terminés par les lignes d'attribution habituelles.

## Compiler, tester, livrer

| Quoi | Commande |
|---|---|
| Scénarios de vérification (JVM, ~6 min) | `./gradlew testDebugUnitTest` |
| Un seul scénario | `./gradlew testDebugUnitTest --tests "*ScenarioTest.t16*"` |
| Vérifier que tout compile (sans tablette) | `./gradlew compileDebugKotlin` |
| APK de débogage local (clé de débogage, ne s'installe pas par-dessus la version publiée) | `./gradlew assembleDebug` |
| APK officiel | `git push` sur `main` → GitHub Actions le compile, le signe et le publie (release `build-N`, fichier `Plan3D-N.apk`) |

- Sous Windows, Claude Code passe par Git Bash : `./gradlew` marche ; dans PowerShell, `.\gradlew.bat`.
- Il faut un JDK 17 et le SDK Android (compileSdk 35). Si Gradle ne trouve pas le SDK, créer `local.properties` avec
  `sdk.dir=C\:\\Users\\<utilisateur>\\AppData\\Local\\Android\\Sdk` (fichier ignoré par git).
- La CI (`.github/workflows/build.yml`) a deux jobs : `build` (APK signé + release) et `tests` (scénarios, en parallèle).
- **Numéro de version** : `versionCode` = numéro du prochain run GitHub Actions (= N de `build-N`), `versionName` en
  `0.x.y`. Dernière livraison : `versionCode 19`, `0.15.0` (build-19). Vérifier le dernier run avant de choisir :
  `gh run list --limit 1`.
- Livraison complète : commande `/livrer` (bump de version, README, commit, push, attente de la CI, téléchargement et
  vérification de l'APK).

## Architecture (`app/src/main/java/com/ambroise/plan3d/`)

Interface **100 % en code** (pas de layouts XML) : helpers `ui/Ui.kt` (boutons, puces, dialogues, champs) et couleurs
`ui/Palette.kt` (thème clair/sombre). Le code de `model/` et `editor/` est du Kotlin pur testable sur la JVM : n'y pas
importer d'API Android (sauf `org.json`).

- `model/` — données et calculs
  - `Project.kt` : projet (niveaux, murs, ouvertures, meubles, zones extérieures, styles de pièces, inspirations, façade,
    acoustique, home cinémas) ; `ProjectStore.kt` : JSON (`ProjectJson`) et stockage.
  - `Geometry.kt` (Vec2, Geo, Bounds), `RoomDetector.kt` (pièces = faces fermées par les murs),
    `RoomPlanner.kt` (placement automatique de meubles), `FurnitureCatalog.kt` (types, familles, géométrie 3D des meubles).
  - `Outdoor.kt` (zones : terrasse, pelouse…), `Pool.kt`, `SunStudy.kt`, `RoomStyle.kt` (ambiances, `RoomLooks`),
    `Inspiration.kt` + `ColorTools.kt` (analyse de couleurs), `Acoustics.kt` / `AcousticAdvisor.kt`, `HomeCinema.kt`.
  - Générateur de maison : `HouseProgram.kt` (fiche + lecture du texte `HousePrompt`), `HouseGen.kt` (plans),
    `HouseInspi.kt` (inspirations du générateur : extérieur, ambiance par pièce).
- `editor/EditorState.kt` — actions d'édition (murs avec fusion/découpe, ouvertures, zones, outils).
- `gl/` — OpenGL ES 2 : `SceneBuilder` (projet → boîtes et maillages), `SceneRenderer`, `TextureLib`, `Sky`,
  `CinemaPath` / `AutoTour` (trajets du mode cinéma, visite auto), `OffscreenRenderer` (export MP4).
- `ui/` — écrans : `MainActivity` (accueil), `EditorActivity` (plan + 3D, le plus gros), `CinemaActivity`,
  `GeneratorActivity`, `AcousticsActivity`, `HomeCinemaActivity`, `PoolDesignerActivity`, exports (`Exporter`, `CahierExporter`).
- `inspi/` — Pinterest et inspirations : partage (`ShareReceiverActivity`), import de liens/tableaux
  (`InspirationImporter`), analyse ML Kit + modèle de style (`InspirationAnalyzer`, `StyleNet`), `GeneratorInbox`.
- `ar/` — scan ARCore (`ScanActivity`), `model3d/` — import de modèles et photo → 3D, `audio/` — mesures et simulation acoustique.
- `assets/interior_style.tflite` — modèle de style entraîné (voir `tools/style-model/`).

## Pièges connus

- **Niveaux** : `p.walls`, `p.furniture`… désignent le niveau actif ; utiliser `wallsOf(li)`, `furnitureOf(li)`,
  `roomsOf(li)` ou `switchLevel(li)` (et revenir au niveau 0). La trémie de l'étage est découpée sous un meuble
  `escalier_*` du niveau inférieur.
- **Murs** : toujours passer par `EditorState.addRect` / `addWall` (fusion des doublons, découpe aux jonctions), jamais
  ajouter deux murs superposés.
- **Noms de pièces** : une pièce en L a un centroïde hors de la pièce ; tester `Geo.pointInPolygon` avant d'utiliser le centroïde.
- **Générateur** : bandes le long de x — rue (3,3 m), couloir (1,1 m), jardin (3,8 m) ; jardin toujours vers +y, le nord du
  projet est tourné selon l'orientation demandée ; l'étage est aligné sur le hall d'escalier (`anchor`).
- Kotlin : pas de `continue` dans un lambda `run {}` / `forEach {}`.
- Les tests tournent sans Android : `isReturnDefaultValues = true`, et de petites versions de `Bitmap`, `Canvas`, `Paint`,
  `Rect`, `LruCache`, `Matrix` dans `app/src/test/java`.

## Scénarios de vérification

`app/src/test/kotlin/com/ambroise/plan3d/scenarios/Txx.kt` : petits programmes qui affichent `ok` / `FAIL` et comptent
leurs échecs dans `fails` ; `ScenarioTest.kt` les lance avec JUnit. Pour une nouvelle fonction, ajouter un `T18.kt`
(paquet `...scenarios.t18`, même style) et sa ligne dans `ScenarioTest`. Avant chaque livraison, tous doivent passer.
