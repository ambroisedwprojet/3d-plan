# Plan 3D — v0.12

Appli Android pour la Galaxy Tab S10+ : scanner une pièce en réalité augmentée, dessiner son plan au S Pen, le voir en 3D en temps réel et réagencer les meubles.

## Ce que contient la v1

- **Scan AR de la pièce** (ARCore) : la tablette détecte le sol, tu vises chaque coin au ras du sol, les murs apparaissent en aperçu. Option « angles droits », puis hauteur sous plafond → la pièce est ajoutée au plan.
- **Scan des meubles** : après les murs (ou seuls), on vise les 2 coins avant et 1 coin arrière au sol, puis le dessus du meuble. L'appli mesure largeur, profondeur et hauteur, prend sa couleur à la caméra, devine son type (à confirmer) et en fait un objet 3D séparé, découpé en pièces, à sa vraie place dans la pièce.
- **Scan des éléments** (étape 2 du scan) : prises, interrupteurs, prises réseau/TV, plafonniers, spots, tableau électrique, radiateurs, arrivées et évacuations d'eau, thermostat, chaudière, ballon, poteaux, poutres, niches, bouches VMC, détecteurs de fumée, cadres, étagères et TV murales, avec une photo pour chacun. Portes et fenêtres mesurées (largeur, hauteur, allège) et hauteur sous plafond mesurée en visant le plafond.
- **Calque Réseaux** à afficher/masquer, et alerte quand un meuble cache une prise, un radiateur ou une arrivée d'eau.
- **Inspirations** : partage une épingle Pinterest (ou une image/un lien depuis Instagram, Chrome, la galerie) vers « Inspiration Plan 3D », ou importe depuis la galerie, un lien ou une photo. Analyse hors ligne : palette, style (scandinave, japandi, industriel, bohème…), matières, meubles reconnus. Liste de meubles à acheter (liens IKEA, Amazon, Google Shopping) aux dimensions adaptées à ta pièce, peintures avec quantité, pipette couleur, styles prêts à l'emploi, application de l'ambiance au projet, planche d'ambiance en PNG.
- **Mètre AR** : mesure de distances entre des points visés (sol, murs, meubles).
- **Plan 2D au S Pen** : murs, pièces rectangulaires, portes, fenêtres, gomme, mesure. Aimantation aux angles, aux murs et à 45°. Cotes automatiques, détection des pièces fermées et surface en m². Saisie des dimensions à la main.
- **S Pen** : le stylet dessine, les doigts déplacent et zooment, la paume est ignorée. Bouton du S Pen maintenu = gomme. Option « dessin au doigt ».
- **3D en temps réel** : murs découpés autour des portes et fenêtres, sols, vues orbite / dessus / visite à hauteur d'yeux, murs coupés.
- **Meubles en pièces 3D** : 95 meubles paramétriques en 12 catégories (salon, chambre, cuisine, salle à manger, salle de bain, bureau, entrée et rangement, enfant, électroménager, éclairage, déco et plantes, extérieur), pièces carrées ou rondes, recalculées selon les dimensions. Déplacement au doigt en 2D comme en 3D, rotation, dos collé au mur automatiquement, couleurs, verrouillage, duplication, renommage.
- **Catalogue** : recherche, favoris (appui long), récents, « Mes meubles », filtre de largeur maximale, style appliqué aux nouveaux meubles.
- **Meuble depuis une photo produit** : on encadre le meuble, on prend un morceau de sa matière, l'appli reconnaît le type (hors ligne), propose ses couleurs ; on saisit les dimensions de la fiche produit.
- **Mode cinéma** (bouton « 🎬 Cinéma » de la vue 3D) : aube, matin, midi, heure dorée, crépuscule, heure bleue, nuit, ou heure au curseur ; vrai soleil calculé d'après l'orientation (rose des vents à tourner au doigt), le lieu et la saison ; ciel en dégradé, soleil, étoiles et lune ; météo (clair, voilé, couvert, brume) ; lampes qui s'allument à la tombée du jour, fenêtres éclairées vues de dehors ; murs qui projettent leur ombre (taches de soleil par les fenêtres) ; eau de piscine animée et reflets au fond ; timelapse d'une journée ; trajets de caméra (tour, survol, visite des pièces par les portes, vers la piscine) ; vue immersive au gyroscope ; format 21:9 ; photo 4K et vidéo MP4 enregistrées dans Téléchargements.
- **Étude d'ensoleillement** : carte des heures de soleil sur le terrain, soleil qui entre par les fenêtres de chaque pièce, heures de soleil sur la piscine.
- **Avant / après** : version « avant » mémorisée (automatiquement avant chaque inspiration appliquée, ou à la main), comparaison côte à côte avec une séparation à glisser.
- **Volets** roulants ou battants par fenêtre, ouverts ou fermés dans le mode cinéma.
- **Équipements de piscine placés en 3D** : jets de massage, buses de refoulement, projecteurs, skimmers, prise balai, bulles au sol, bonde de fond ; à poser, glisser ou retirer au doigt dans la vue 3D ou l'aperçu du studio, à la bonne profondeur, avec conseils de disposition et budget.
- **IA de style entraînée** (modèle embarqué de 3 Mo, hors ligne) : reconnaît le style (bohème, industriel, minimaliste, contemporain, scandinave) et le type de pièce des inspirations ; voir `tools/style-model`.
- **Inspiration pour une pièce** : depuis le panneau d'une pièce (« ✨ Inspirer cette pièce ») ou depuis l'écran Inspirations (« Appliquer à une pièce »). Source : une ou toutes tes inspirations, un style tout prêt, une photo de pièce trouvée sur internet ou prise dans la galerie. La pièce reçoit ses propres murs (côté pièce seulement, un mur mitoyen peut avoir deux couleurs) et son propre sol ; les meubles déjà là peuvent être recolorés.
- **Meubles assortis, placés automatiquement** selon le type de pièce et l'inspiration : contre les murs, sans chevauchement, portes dégagées, fenêtres libres des meubles hauts ; table basse devant le canapé, meuble TV en face, chevets de chaque côté du lit, chaises autour de la table, plantes dans les coins.
- **Modèles 3D d'après des photos internet** : pour chaque meuble, recherche de photos produit (Bing Images, DuckDuckGo en secours), note de chaque photo (fond uni, forme proche, couleur voulue), détourage, angle de prise de vue retrouvé, largeur ajustée aux proportions, taille du volume dans la forme type du meuble, couleurs de la photo sur chaque sommet, surface lissée. Choix manuel possible (« 📷 Photos », galerie) ; les tapis reprennent le motif de la photo. Les modèles rejoignent « Mes meubles » avec le lien du produit.
- **Jardin et piscine dans un projet de maison** : bouton « 🌳 Jardin & piscine » (jardin créé autour de la maison, plus grand côté sud ; piscine placée au sud), zones, clôtures et mobilier d'extérieur.
- **Studio piscine** (aperçu 3D en direct, de jour ou de nuit) : forme (rectangle, ovale, ronde, haricot, en L, romaine, couloir de nage, libre), dimensions et orientation, implantation (enterrée, semi-enterrée, hors-sol), profondeur (fond plat, pente, fosse) et sens, structure (liner, coque, béton, bois, baignade naturelle), revêtement (liner, liner 3D, mosaïque, carrelage, enduit, gelcoat) et couleur qui teinte l'eau, bord (skimmers, miroir, débordement), margelles et plage, escalier (romain, droit, d'angle, échelle), banquette, plage immergée, toboggan (droit, courbe, spirale ; côté et couleur), plongeoir, nage à contre-courant, jets, spa débordant, cascade, éclairage LED (blanc, bleu, multicolore), couverture (bâche, volet, abri bas ou haut, lames), sécurité, chauffage, traitement, douche, local technique ; volume, filtration, pompe à chaleur, sel, budget indicatif et démarches.
- **Étages** : rez-de-chaussée, étages et mezzanines (bouton 🏢 en haut) ; murs du contour recopiés à l'étage, niveau du dessous en filigrane sur le plan, dalles et trémies d'escalier en 3D, escaliers à la bonne hauteur, garde-corps vitrés, affichage des étages du dessus à la demande.
- **Cahier des charges en PDF** (Exporter › Cahier des charges) : couverture avec vue 3D, plan coté de chaque niveau, pièces et surfaces, peinture et sols, mobilier, éléments techniques, palette, extérieur (quantités, budget, ensoleillement, démarches) et crédits des modèles 3D ; partage direct.
- **Extérieur** : projet « Extérieur » avec terrain (limites, pente par coin, déblai/remblai), terrasses (bois, composite, dalles sur plots, carrelage, béton ; lames, lambourdes et plots comptés), piscines rectangulaires, rondes ou haricot (profondeur, plage, escalier, volume en litres), pelouses (semis, rouleau, synthétique), massifs, potager, allées (gravier en tonnes, dalles, pavés), bassins, dalles béton ; clôtures, murets, haies et murs de soutènement ; pergola, spa, abri, barbecue, cuisine d'été, carport, portail, éclairage et arrosage. Orientation du nord, soleil réel en 3D (mois et heure, lever/coucher), heures d'ensoleillement par zone, quantités et budget avec prix modifiables, rappels d'urbanisme indicatifs (à vérifier en mairie).
- **Meuble depuis un plan coté** : on encadre les vues de face, de côté et de dessus d'une fiche produit (ou des photos sur fond clair) ; l'appli détecte les silhouettes en ignorant les cotes et les textes, on saisit les dimensions, et le meuble est reconstruit en 3D (intersection des silhouettes, découpé en pavés).
- **Forme 3D d'un meuble au capteur de profondeur** : après avoir mesuré sa boîte au scan, on tourne autour du meuble ; les mesures de profondeur sculptent sa forme (approximative) avec ses couleurs.
- **Modèles 3D gratuits** : navigateur intégré vers Sketchfab, Poly Pizza, Kenney, Quaternius, Poly Haven, 3D Warehouse, BlenderKit, Free3D et CGTrader. Un modèle téléchargé est importé directement, avec le lien de la page, l'auteur et la licence devinée (CC0, CC BY…), gardés dans Mes meubles.
- **Import de fichiers 3D** : GLB, glTF, OBJ (+ MTL), FBX binaire, Collada (.dae, .kmz), 3DS, STL et archives ZIP (choix du modèle dans un pack). Aperçu 3D, redressement, unité (m, cm, mm, pouces), mise à l'échelle aux dimensions réelles, catégorie ; les très gros modèles sont allégés automatiquement.
- **Matières** : 29 matières intégrées (parquets, point de Hongrie, carrelage, carreaux de ciment, béton ciré, marbre, terrazzo, briques, pierre, lambris, zellige, lin, velours, bouclette, cuir, cannage, rotin, métal, pelouse, gravier, lames de terrasse, dalles, pavés, eau…) et matières prises en photo (sol, murs, meubles), avec raccord invisible.
- **Rendu** : ombres portées au sol, vue de nuit éclairée par les lampes, plafonniers et spots ; thème clair ou sombre.
- **Écran partagé** 2D + 3D, annuler / rétablir, sauvegarde automatique hors ligne.
- **Exports** dans Téléchargements › Plan3D : plan coté en PDF, image PNG, capture 3D, fichier projet (.json) ; import de projet.

## Installer l'APK

1. Télécharge `Plan3D-xx.apk` depuis l'onglet **Releases** du dépôt (ou l'onglet **Actions** → dernier build → *Artifacts*).
2. Ouvre-le sur la tablette et autorise « Installer des applis inconnues » pour ton navigateur ou Mes fichiers.
3. Au premier scan, l'appli peut te demander d'installer/mettre à jour « Services Google Play pour la RA ».

## Compiler

- **Automatique** : chaque `push` sur `main` lance `.github/workflows/build.yml`, qui compile l'APK signé et le publie dans *Releases*.
- **Android Studio** : ouvre le dossier, attends la synchro Gradle, puis *Build › Build APK(s)*.

La clé de signature n'est pas dans le dépôt : GitHub la lit dans le secret `KEYSTORE_B64`, pour que chaque nouvelle version s'installe par-dessus l'ancienne.

## Feuille de route

| Version | Contenu |
|---|---|
| v1 (celle-ci) | Scan AR, mètre AR, plan 2D au S Pen, 3D temps réel, meubles en pièces 3D, couleurs, exports |
| v2 — Meubles & AR | Meubles scannés séparés en objets 3D (31), portes/fenêtres pendant le scan, photos sur les murs, maillage 3D brut, reconnaissance des meubles, placement AR dans la vraie pièce, import .glb/.obj, ombres réalistes, bibliothèque de meubles scannés, « est-ce que ça rentre ? », alertes de passage, objets muraux et empilés, groupes |
| v3 — Plans avancés | Étages, annotations, variantes A/B, prises et radiateurs, calques, quantités (peinture, parquet), budget, avant/après, ensoleillement, fusion de scans, vidéo de visite |
| v4 — Déco & inspiration (IA hors ligne) | Import Pinterest, analyse d'ambiance, liste de meubles et de peintures, « appliquer le style », planche d'ambiance, styles prêts à l'emploi, pipette couleur |
| v5 — Architecture d'intérieur | Règles de déco, plan d'éclairage, matériaux réalistes, travaux virtuels, meubles sur mesure avec liste de découpe, cuisine/salle de bain, textiles, plantes, liste de courses, agencements proposés automatiquement |
