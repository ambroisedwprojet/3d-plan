# Compréhension du texte du générateur — plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Comprendre un texte libre (IA Gemini en ligne, règles enrichies hors ligne) et respecter dans le générateur les nouveaux réglages du palier 1.

**Architecture:** `HouseProgram` gagne des champs ; `HouseGen` les respecte. `model/HouseLLM.kt` (Kotlin pur) construit la requête Gemini et valide la réponse JSON ; `inspi/GeminiClient.kt` fait l'appel HTTP. `GeneratorActivity` essaie l'IA puis retombe sur `HousePrompt.parse`. Un corpus de textes annotés sert de banc d'essai (scénario T18).

**Tech Stack:** Kotlin, Android (compileSdk 35), `org.json`, `HttpURLConnection`, scénarios JVM (JUnit).

**Spec:** `docs/superpowers/specs/2026-12-04-comprehension-prompt-design.md`

## Global Constraints

- Réponses et textes de l'appli en français soigné (« guillemets », m², accents, emojis dans les boutons).
- `model/` et `editor/` : aucune API Android (sauf `org.json`).
- Jamais de clé API dans le code, le dépôt ni l'APK ; elle est saisie par Ambroise et stockée dans `getSharedPreferences("plan3d", MODE_PRIVATE)` clé `"gemini_key"`.
- Valeurs par défaut des nouveaux champs = comportement actuel inchangé (T01–T17 doivent toujours passer).
- Aucun appel réseau pendant les tests.
- Commits en français terminés par `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Correction de la spec : `HouseProgram` n'est pas sauvegardé dans le projet (il ne vit que dans `GeneratorActivity`) ; aucun changement de `ProjectJson` n'est nécessaire.
- Le toit n'existe pas dans `SceneBuilder` : `roof` est compris et affiché mais toujours ajouté aux `wishes` (« Toit monopente : pas encore dessiné en 3D »).

## Review Focus

- Réponse IA avec des valeurs hors bornes (`bedrooms: 40`, `area: 5`) → bornées comme dans le lecteur à règles, jamais de plantage du générateur.
- Réponse IA tronquée, vide, entourée de ```` ```json ````, ou champ du mauvais type → `parseResponse` renvoie `null` ou ignore le champ ; repli hors ligne.
- Clé absente / invalide (HTTP 400/403) / quota (429) / pas de réseau / délai dépassé → lecture hors ligne + message clair, l'écran ne reste pas bloqué.
- Texte qui contredit le programme déjà réglé à la main (« finalement plain-pied ») → le texte l'emporte seulement sur les champs qu'il mentionne.
- Combinaisons impossibles (`suiteLevel = 1` avec `levels = 1`, `kidsLevel = 1` en plain-pied, `offices = 4` dans 60 m²) → normalisées dans `HouseProgram.normalize()`, le générateur produit au moins une variante.

---

### Task 1: Programme enrichi

**Files:**
- Modify: `app/src/main/java/com/ambroise/plan3d/model/HouseProgram.kt:6-106`
- Create: `app/src/test/kotlin/com/ambroise/plan3d/scenarios/T18.kt` (paquet `com.ambroise.plan3d.scenarios.t18`, même style que T17 : `fails`, `check`)
- Modify: `app/src/test/kotlin/com/ambroise/plan3d/scenarios/ScenarioTest.kt` (ligne `t18_comprehension_du_texte`)

**Interfaces:**
- Produces (champs de `HouseProgram`, défauts entre parenthèses) : `offices: Int` (0), `suiteLevel: Int` (-1 auto, 0 RDC, 1 étage), `kidsLevel: Int` (-1), `kidsBathroom: Boolean` (false), `pantry: Boolean` (false), `entryHall: Boolean` (false), `garageAttached: Boolean` (true), `terraceMaterial: String` (""), `poolInfinity: Boolean` (false), `sauna: Boolean` (false), `stove: Boolean` (false), `roof: String` (""), `facadeText: String` (""), `budget: String` (""), `slope: Boolean` (false), `wishes: MutableList<String>` (vide).
- `var office: Boolean` devient une propriété calculée : `get() = offices > 0`, `set(v) { offices = if (v) maxOf(1, offices) else 0 }` (l'écran et le lecteur l'utilisent déjà).
- `fun normalize(): HouseProgram` (renvoie `this`) : `suiteLevel`/`kidsLevel` ramenés à -1 si `levels == 1` ; `offices` borné 0..4 ; `budget` ∈ {"", "econome", "confort", "luxe"} sinon "" ; `roof` ∈ {"", "deux_pans", "quatre_pans", "monopente", "plat"} sinon "".
- `copy()` copie tous les nouveaux champs (et `wishes` en nouvelle liste).
- `summary()` : « 2 bureaux », « suite au rez-de-chaussée », « cellier », « entrée avec rangements », « sauna », « poêle à bois », « terrasse bois », « piscine à débordement », « budget maîtrisé » ; plus une ligne `"⏳ Pas encore possible" to wishes.joinToString(" · ")` si non vide.

- [ ] **Step 1: Write the failing test** — dans `T18.kt`, `fun programme()` :
```kotlin
val p = HouseProgram(); check("défaut : 0 bureau", p.offices == 0 && !p.office)
p.office = true; check("office=true → 1 bureau", p.offices == 1)
p.offices = 2; val c = p.copy(); c.wishes.add("x"); check("copie indépendante", c.offices == 2 && p.wishes.isEmpty())
val q = HouseProgram(levels = 1, suiteLevel = 0, offices = 9, roof = "dome").normalize()
check("normalise", q.suiteLevel == -1 && q.offices == 4 && q.roof == "")
check("résumé bureaux", HouseProgram(offices = 2).summary().any { it.second.contains("2 bureaux") })
```
- [ ] **Step 2:** `./gradlew testDebugUnitTest --tests "*ScenarioTest.t18*"` → échec de compilation (champs absents).
- [ ] **Step 3:** ajouter les champs, `office` calculé, `normalize()`, `copy()`, `summary()` dans `HouseProgram.kt`. Ajouter les nouveaux paramètres **à la fin** du constructeur, après `inspirations`, en paramètres nommés, pour ne pas casser les appels positionnels.
- [ ] **Step 4:** relancer t18 → PASS ; puis `./gradlew testDebugUnitTest` → tout PASS.
- [ ] **Step 5:** commit « Générateur : nouveaux réglages du programme (bureaux, niveaux, cellier…) ».

### Task 2: Le générateur respecte les nouveaux réglages

**Files:**
- Modify: `app/src/main/java/com/ambroise/plan3d/model/HouseGen.kt` (`Need` l.80, `need()` l.89, `streetCells` l.236, `variants` l.284, règles d'adjacence l.380-390, `realize` l.528, score l.624-660, extérieur l.~860)
- Modify: `app/src/main/java/com/ambroise/plan3d/model/FurnitureCatalog.kt` (nouveau type `sauna`, famille `EXT_CON`, 2.2 × 2.0 × 2.3 m, bois, géométrie : réutiliser la branche `abri_jardin` l.918)
- Test: `T18.kt`, `fun generateur()`

**Interfaces:**
- Consumes: champs de la Task 1.
- `Need.office: Float` devient `Need.offices: ArrayList<Float>` (9 m² chacun, même mise à l'échelle 7..16) ; chaque endroit qui ajoute une `Cell("Bureau", …)` ajoute une cellule par bureau, nommées « Bureau 1 », « Bureau 2 » quand il y en a plusieurs.
- `pantry` → `Cell("Cellier", "cellier", 4f, 1.4f, 0.8f)` côté rue, placée juste après la cuisine ; règle d'adjacence `"cellier" to listOf("cuisine", "sejour", "buanderie")`.
- `entryHall` → `n.entry = 9f` (au lieu de 6) + `Cell("Placard d'entrée", "placard", …)` dans l'entrée.
- `suiteLevel == 0` → la variante `suite_rdc` reçoit +15 au score ; `suiteLevel == 1` → les variantes avec suite à l'étage reçoivent +15. Pareil `kidsLevel == 1` (variantes à étage avec chambres en haut).
- `kidsBathroom` → au moins une salle d'eau au même niveau que les chambres d'enfants (`bathrooms` porté à ≥ 1).
- `budget == "econome"` → échelle de surface × 0,9 et +15 aux variantes `compacte` / `compacte_etage` ; `"luxe"` → × 1,1.
- `stove` → meuble `poele` posé dans le séjour (par `RoomPlanner` comme les autres essentiels) ; `sauna` → meuble `sauna` dans le jardin, à ≥ 2 m de la maison et de la piscine.
- `terraceMaterial == "bois"` → la zone terrasse prend la texture bois existante (celle de `"terrasse_bois"`) ; `"pierre"`/`"carrelage"` → couleur pierre claire.
- `poolInfinity` → seulement ajouté au titre/descriptif (« piscine à débordement ») ; aucune géométrie.
- `facadeText` → `HouseInspi`-style : contient « bois brûlé » / « shou sugi ban » → texture `b:bois` + couleur `0xFF2B2622` ; « bois » → `b:bois` ; « blanc »/« enduit » → enduit blanc ; « pierre » → teinte pierre. Appliqué via `p.facadeColor` / `p.facadeTexture` comme l.862, seulement si aucune inspiration de façade n'est déjà appliquée.
- `garageAttached == false`, `slope`, `roof != ""` → ajoutés à `prog.wishes` par `normalize()` (« Garage séparé », « Terrain en pente », « Toit … ») : pas de géométrie au palier 1.

- [ ] **Step 1: Write the failing tests** — `fun generateur()` dans `T18.kt` :
```kotlin
fun rooms(v: HouseVariant) = (0 until v.project.levels.size).flatMap { li -> v.project.roomNamesOf(li).values }
val a = HouseGen.generate(HouseProgram(bedrooms = 3, offices = 2, pantry = true, entryHall = true))
check("2 bureaux", a.isNotEmpty() && rooms(a[0]).count { it.startsWith("Bureau") } == 2)
check("cellier", rooms(a[0]).any { it == "Cellier" })
val b = HouseGen.generate(HouseProgram(levels = 2, bedrooms = 3, suite = true, suiteLevel = 0, kidsLevel = 1, kidsBathroom = true).normalize())
check("suite au RDC en tête", b.isNotEmpty() && b[0].project.roomNamesOf(0).values.any { it.startsWith("Suite") })
val c = HouseGen.generate(HouseProgram(bedrooms = 2, stove = true, sauna = true, budget = "econome"))
check("poêle", c.isNotEmpty() && c[0].project.furnitureOf(0).any { it.type == "poele" })
check("sauna", c[0].project.furnitureOf(0).any { it.type == "sauna" })
check("économe : compacte en tête", c[0].title.startsWith("Compacte"))
val d = HouseGen.generate(HouseProgram(area = 60f, bedrooms = 2, offices = 4).normalize())
check("programme chargé : au moins une variante", d.isNotEmpty())
```
(adapter `v.project.levels.size` au vrai nom du compteur de niveaux dans `Project`.)
- [ ] **Step 2:** lancer t18 → FAIL sur ces lignes.
- [ ] **Step 3:** implémenter les règles ci-dessus dans `HouseGen.kt` et le type `sauna` dans `FurnitureCatalog.kt`.
- [ ] **Step 4:** t18 → PASS ; `./gradlew testDebugUnitTest` → T01–T18 PASS (T14/T15/T17 couvrent le générateur et ne doivent pas bouger).
- [ ] **Step 5:** commit « Générateur : plusieurs bureaux, suite au choix, cellier, sauna, poêle, budget ».

### Task 3: Lecture par l'IA (partie testable)

**Files:**
- Create: `app/src/main/java/com/ambroise/plan3d/model/HouseLLM.kt`
- Create: `app/src/test/resources/prompts/llm_ok_1.json`, `llm_ok_2.json`, `llm_ok_3.json` (réponses Gemini enregistrées, écrites à la main, pour les 3 textes de référence), `llm_bad_bounds.json`, `llm_fenced.json`, `llm_garbage.txt`
- Test: `T18.kt`, `fun llm()`

**Interfaces:**
- `object HouseLLM`
  - `const val MODEL = "gemini-2.5-flash"` (seul endroit à changer ; vérifier le modèle gratuit le plus récent au moment du codage)
  - `fun endpoint(key: String): String` = `"https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$key"`
  - `fun buildRequest(text: String, base: HouseProgram): JSONObject` — `systemInstruction` (rôle d'architecte, règles de déduction listées dans la spec §2, obligation de `wishes`), `contents` (texte + programme actuel en JSON), `generationConfig.responseMimeType = "application/json"`, `generationConfig.responseSchema` = un objet avec tous les champs de `HouseProgram` (sauf `inspirations`, `name`) en optionnel, plus `understood: [{label, reason}]` et `wishes: [string]`.
  - `fun parseResponse(raw: String, base: HouseProgram): LlmResult?` — accepte la réponse HTTP complète de Gemini (`candidates[0].content.parts[0].text`) **ou** directement le JSON du programme ; retire un éventuel ```` ```json ```` ; applique seulement les champs présents, avec les mêmes bornes que `HousePrompt.parse` (chambres 0..8, surface 30..600, piscine 2..25 × 2..12, sièges 1..14, écran 55..200, orientation ∈ `HousePrompt.orientations`, `stairType`/`stairPlace` ∈ listes de `HousePrompt`, style ∈ `StylePresets`) ; puis `normalize()`. `null` si rien d'exploitable.
- `class LlmResult(val program: HouseProgram, val understood: List<String>, val wishes: List<String>)` — `understood` déjà formaté « 🛏️ 2 chambres — pour 4 personnes ».

- [ ] **Step 1: Write the failing tests** — `fun llm()` :
```kotlin
fun res(n: String) = T18::class.java.getResource("/prompts/$n")!!.readText()   // ou objet ancre équivalent
val r1 = HouseLLM.parseResponse(res("llm_ok_1.json"), HouseProgram())
check("texte 1 : 140 m², 2 bureaux, suite RDC, enfants étage", r1 != null && r1.program.area == 140f && r1.program.offices == 2 && r1.program.suiteLevel == 0 && r1.program.kidsLevel == 1 && r1.program.kidsBathroom && r1.program.poolInfinity && r1.program.terraceMaterial == "bois" && r1.program.garden == "sud")
val r2 = HouseLLM.parseResponse(res("llm_ok_2.json"), HouseProgram())
check("texte 2 : îlot, cellier, hall, garage double, façade", r2 != null && r2.program.island && r2.program.pantry && r2.program.entryHall && r2.program.doubleGarage && r2.program.facadeText.contains("bois") && r2.wishes.any { it.contains("L") })
val r3 = HouseLLM.parseResponse(res("llm_ok_3.json"), HouseProgram())
check("texte 3 : chalet 2 chambres, poêle, sauna, économe, monopente en souhait", r3 != null && r3.program.bedrooms == 2 && r3.program.stove && r3.program.sauna && r3.program.budget == "econome" && r3.wishes.any { it.contains("monopente", true) })
val rb = HouseLLM.parseResponse(res("llm_bad_bounds.json"), HouseProgram())
check("bornes", rb != null && rb.program.bedrooms == 8 && rb.program.area == 30f)
check("bloc ```json``` accepté", HouseLLM.parseResponse(res("llm_fenced.json"), HouseProgram()) != null)
check("réponse illisible → null", HouseLLM.parseResponse(res("llm_garbage.txt"), HouseProgram()) == null)
val base = HouseProgram(levels = 2); val r4 = HouseLLM.parseResponse("""{"pool":true}""", base)
check("champs absents conservés", r4 != null && r4.program.levels == 2 && r4.program.pool)
val req = HouseLLM.buildRequest("maison 3 chambres", HouseProgram())
check("requête JSON contrainte", req.getJSONObject("generationConfig").getString("responseMimeType") == "application/json")
check("pas de clé dans la requête", !req.toString().contains("key="))
```
- [ ] **Step 2:** t18 → FAIL (classe absente).
- [ ] **Step 3:** écrire `HouseLLM.kt` et les fichiers de réponse.
- [ ] **Step 4:** t18 → PASS.
- [ ] **Step 5:** commit « Générateur : lecture du texte par IA (requête et validation) ».

### Task 4: Lecteur hors ligne enrichi + corpus

**Files:**
- Create: `app/src/test/resources/prompts/corpus.jsonl` — ~200 lignes `{"text": "...", "expect": {champ: valeur, ...}}`, seulement les champs que le texte détermine. Variété : courts / longs, fautes de frappe, sans accents, implicites (« pour 5 personnes », « on télétravaille à deux », « famille avec trois ados »), négations (« pas de garage », « sans étage »), unités (« 140m2 », « 140 m carrés »), les 3 textes d'Ambroise. Rédigé par Claude, aucune image ni texte Pexels.
- Modify: `app/src/main/java/com/ambroise/plan3d/model/HouseProgram.kt` (`HousePrompt.parse`, l.135-243)
- Test: `T18.kt`, `fun corpus()`

**Interfaces:**
- `HousePrompt.parse` garde sa signature ; remplit aussi les nouveaux champs : « pour N personnes » → `bedrooms = ceil((N-2)/2)+1` borné 1..6 (4 → 2, 5 → 3) ; « télétravaill… à deux / tous les deux » ou « deux bureaux » → `offices = 2` ; « suite … rez-de-chaussée / rdc / plain-pied » → `suiteLevel = 0` ; « chambres … à l'étage » → `kidsLevel = 1`, `levels = 2` ; « leur (propre) salle d'eau » → `kidsBathroom` ; « cellier » → `pantry = true` (ne coche plus la buanderie) ; « hall », « vraie entrée », « rangements à l'entrée » → `entryHall` ; « débordement » → `poolInfinity` ; « terrasse bois » → `terraceMaterial = "bois"` ; « sauna » → `sauna` ; « poêle » → `stove` ; « monopente », « toit plat », « deux pans », « quatre pans » → `roof` ; « bardage … », « façade … », « enduit … » → `facadeText` (le groupe nominal) ; « pas (trop) cher », « petit budget », « économique » → `budget = "econome"` ; « pente » → `slope` ; « chalet » → `style` bois/montagne le plus proche dans `StylePresets` + `terraceMaterial = "bois"` ; « en L », « patio », « loin du salon », « ne pas voir le salon » → ajoutés à `wishes`.
- Fin de `parse` : `p.normalize()`.

- [ ] **Step 1: Write the failing test** — `fun corpus()` : pour chaque ligne, `HousePrompt.parse(text).first`, comparer chaque champ de `expect` (par réflexion simple : `when (champ)` sur la liste des champs) ; compter réussites par champ ; afficher le taux global et les 10 champs les plus ratés ; puis
```kotlin
check("corpus : ≥ 85 % des champs attendus", ok * 100 >= total * 85)
check("3 textes de référence : 100 % des champs couverts par les règles", refFails == 0)
```
(85 % est un plancher de départ : après la première mesure, le monter à la valeur atteinte arrondie à 5 % en dessous.)
- [ ] **Step 2:** t18 → FAIL (taux bas, champs absents).
- [ ] **Step 3:** enrichir `HousePrompt.parse` jusqu'à passer les deux seuils, sans régression T01–T17.
- [ ] **Step 4:** `./gradlew testDebugUnitTest` → tout PASS.
- [ ] **Step 5:** commit « Générateur : le lecteur hors ligne comprend les tournures naturelles (corpus de 200 textes) ».

### Task 5: Écran — clé, appel en ligne, repli, affichage

**Files:**
- Create: `app/src/main/java/com/ambroise/plan3d/inspi/GeminiClient.kt`
- Modify: `app/src/main/java/com/ambroise/plan3d/ui/GeneratorActivity.kt` (`read()` l.423, barre d'outils / panneau, liste « compris »)

**Interfaces:**
- Consumes: `HouseLLM.buildRequest`, `HouseLLM.endpoint`, `HouseLLM.parseResponse`, `LlmResult`, `HousePrompt.parse`.
- `object GeminiClient { fun ask(key: String, text: String, base: HouseProgram): Outcome }` — POST JSON, connect 8 s / read 15 s, sur le fil `worker` existant. `sealed class Outcome { class Ok(val r: LlmResult); class Fail(val reason: String) }` avec `reason` : « pas de réseau », « clé refusée » (400/401/403), « quota atteint, réessaie plus tard » (429), « réponse illisible ».
- `read()` : si clé présente et texte non vide → statut « 🤖 Je lis ton texte… », bouton « Lire » désactivé, appel sur `worker` ; `Ok` → `prog = r.program`, `understood = r.understood`, source « 🤖 Lu par l'IA » ; `Fail` ou pas de clé → `HousePrompt.parse` comme aujourd'hui, source « 📴 Lecture simplifiée (hors ligne) » + raison. Garde `job`/`closed` comme `generate()` pour ignorer une réponse arrivée trop tard.
- Panneau : ligne source, liste « compris », puis section « ⏳ Pas encore possible » (`prog.wishes`).
- Réglage : bouton « 🔑 Clé IA » dans le panneau du générateur → `Ui.dialog` avec champ texte, lien d'explication « Créer une clé gratuite sur aistudio.google.com », boutons « Enregistrer » / « Effacer » ; stockage `plan3d` / `gemini_key`. Jamais affichée en clair après enregistrement (montrer « •••• » + 4 derniers caractères).

- [ ] **Step 1:** `./gradlew compileDebugKotlin` après écriture de `GeminiClient.kt` → BUILD SUCCESSFUL.
- [ ] **Step 2:** brancher `read()`, le panneau et le réglage ; `./gradlew compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 3:** `./gradlew testDebugUnitTest` → tout PASS ; `./gradlew assembleDebug` → APK produit.
- [ ] **Step 4:** `git grep -n "AIza"` → aucun résultat (aucune clé Google dans le dépôt).
- [ ] **Step 5:** commit « Générateur : lecture par IA avec clé personnelle et repli hors ligne ».

Livraison ensuite par `/livrer` (version 0.16.0), README : section « Décrire sa maison avec ses mots » + comment obtenir la clé gratuite.
