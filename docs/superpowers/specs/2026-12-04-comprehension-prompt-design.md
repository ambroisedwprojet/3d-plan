# Générateur de maison : mieux comprendre le texte libre

Date : 2026-12-04 · Statut : à valider par Ambroise

## Pourquoi

Le lecteur actuel (`HousePrompt.parse`, règles et mots-clés) ignore sans le dire tout ce qui est écrit naturellement :
usages (« on télétravaille tous les deux »), implicites (« pour 4 personnes »), ambiance et architecture
(« en L pour protéger le patio du vent »). Ambroise veut pouvoir taper ses envies avec ses mots et obtenir un plan fidèle.

Textes de référence (doivent être « parfaitement » compris) :
1. Maison familiale 140 m², pente douce, sud, deux bureaux au calme loin du salon, pièce de vie ouverte sur terrasse bois,
   piscine à débordement, suite au RDC, deux chambres d'enfants à l'étage avec leur salle d'eau.
2. Villa moderne californienne en L autour d'un patio, bardage bois brûlé, grandes baies, hall avec rangements qui cache
   le salon, cuisine îlot + cellier caché derrière, garage double intégré.
3. Petit chalet cosy en bois pour 4, montagne moderne, toit monopente, poêle à bois au centre, pas trop cher, sauna extérieur.

## Objectifs

- Comprendre un texte libre en français et le traduire en programme de maison, en déduisant ce qui n'est pas dit.
- Dire honnêtement ce qui a été compris **et ce qui ne peut pas (encore) être réalisé**.
- Marcher sans réseau (moins bien) et à coût zéro.
- Ajouter au programme et au générateur les réglages « faciles » qu'exigent les trois textes (palier 1).

## Hors sujet (pour ce projet)

- Magnific (rendu visuel) : plus tard.
- Palier 2 du générateur : forme en L / patio, hall qui masque le salon, pente du terrain réellement modélisée,
  « loin du salon » comme contrainte de placement. Projet suivant ; d'ici là ces envies sont listées comme « pas encore possibles ».

## Anti-objectifs

- Une IA qui invente : chaque valeur doit venir du texte ou d'une déduction raisonnable affichée comme telle.
- Une clé API dans le dépôt (dépôt public) ou dans l'APK.
- Une appli inutilisable hors ligne.

## Approches étudiées

| | Pour | Contre |
|---|---|---|
| **A. LLM en ligne (choisie, avec B)** — le texte part vers un LLM gratuit qui renvoie un JSON imposé | comprend les implicites et les tournures imprévues | clé API à saisir, quotas, réseau requis |
| **B. Corpus d'entraînement (choisie, avec A)** — centaines de textes + fiche attendue, rédigés par Claude, pour enrichir les règles et vérifier les deux chemins | zéro coût, hors ligne, sert de banc d'essai | les règles restent fragiles seules |
| Ollama local | gratuit, privé | exige un PC allumé sur le réseau ; écarté |

Ambroise a choisi **A + B**.

## Conception

### 1. Programme enrichi (`HouseProgram`, palier 1)

Nouveaux champs (valeurs par défaut = comportement actuel) :
- `offices: Int` (remplace le booléen `office`, gardé en lecture pour la compatibilité JSON).
- `suiteLevel: Int` (0 = RDC, 1 = étage, -1 = auto) ; `kidsLevel` idem pour les autres chambres.
- `kidsBathroom: Boolean` (salle d'eau dédiée aux chambres d'enfants).
- `pantry: Boolean` (cellier attenant à la cuisine, distinct de la buanderie).
- `entryHall: Boolean` (vraie entrée avec placards ; sans garantie de masquer le salon au palier 1).
- `garageAttached: Boolean`.
- `terraceMaterial: String` ("", "bois", "pierre", "carrelage").
- `poolInfinity: Boolean` (aspect seulement).
- `sauna: Boolean` (meuble/abri extérieur), `stove: Boolean` (poêle dans le séjour).
- `roof: String` ("", "deux_pans", "quatre_pans", "monopente", "plat") — utilisé au rendu 3D si `SceneBuilder` le permet,
  sinon listé « pas encore possible ».
- `facadeText: String` (« bardage bois brûlé », « enduit blanc »…) traduit en `facadeColor` / `facadeTexture` existants.
- `budget: String` ("", "econome", "confort", "luxe") : « pas trop cher » → maison compacte, plain-pied si possible.
- `slope: Boolean` (noté, sans effet sur le plan au palier 1).
- `wishes: List<String>` : envies comprises mais non réalisables, affichées telles quelles.

`HouseGen` est adapté pour respecter `offices`, `suiteLevel`/`kidsLevel`, `kidsBathroom`, `pantry`, `entryHall`,
`garageAttached`, sauna, poêle, terrasse, façade, budget. Chaque nouveau champ est sauvegardé dans le JSON du projet.

### 2. Lecture par LLM (`model/PromptLLM.kt` + appel réseau dans `inspi/` ou `ui/`)

- Fournisseur par défaut : **Gemini Flash** (API REST, sortie JSON contrainte par un schéma). Groq en second choix
  configurable (même interface). Le code de construction de la requête et de lecture de la réponse vit dans `model/`
  (Kotlin pur, `org.json`, testable) ; seul l'envoi HTTP (`HttpURLConnection`, déjà utilisé dans le projet) est côté Android.
- Instructions système en français : rôle d'architecte, schéma complet, règles de déduction (personnes → chambres,
  télétravail à N → N bureaux, « chalet » → bois + toit, « pas cher » → compact…), obligation de mettre dans `wishes`
  tout ce qui ne rentre pas dans le schéma, et `reasons` : courte phrase par déduction.
- La réponse est validée (bornes identiques à celles du lecteur à règles) puis fusionnée dans le programme courant.
- Clé API : saisie par Ambroise dans un réglage de l'écran Générateur, stockée dans les préférences privées de l'appli.
  Jamais dans le code, le dépôt ni l'APK.
- Délai max ~15 s ; en cas d'échec (hors ligne, pas de clé, quota, JSON invalide) → lecteur à règles, avec un message
  « Lecture simplifiée (hors ligne) ».

### 3. Lecteur à règles amélioré (hors ligne)

`HousePrompt.parse` gagne les synonymes et déductions tirés du corpus (personnes → chambres, « télétravaille » →
bureaux, « chalet », « monopente », « sauna », « cellier », « débordement », niveaux de la suite…) et remplit les
nouveaux champs quand il le peut.

### 4. Corpus (B)

`app/src/test/resources/prompts/corpus.jsonl` : ~200 textes variés (courts, longs, fautes, implicites, négations) avec
la fiche attendue (champs pertinents seulement). Les trois textes d'Ambroise en font partie.
Scénario **T18** : le lecteur à règles doit atteindre un taux de réussite minimum par champ (seuil fixé après la
première mesure, puis ne doit plus baisser), et les trois textes de référence doivent passer à 100 % sur les champs
qu'il peut couvrir. Le chemin LLM est testé avec des réponses enregistrées (pas d'appel réseau en test).

### 5. Écran

Après « Lire », la liste « compris » montre :
- ✅ ce qui a été compris, avec la déduction en petit (« 4 personnes → 2 chambres ») ;
- ⏳ « Pas encore possible » : les `wishes` ;
- l'origine de la lecture (IA ou hors ligne).

## Laissé au constructeur

- Prompt système exact et schéma JSON détaillé.
- Choix précis du modèle Gemini (le plus récent gratuit au moment du codage).
- Rendu 3D du toit monopente : si trop coûteux, le garder dans `wishes`.

## Limites honnêtes

- Rien de ceci ne sera essayé sur la tablette avant la livraison : l'appel réseau réel ne sera testé qu'avec la clé d'Ambroise.
- L'offre gratuite de Gemini peut servir à l'entraînement de Google : les textes de maison partent chez Google.
