# Modèle de style d'intérieur

Modèle embarqué dans l'appli (`app/src/main/assets/interior_style.tflite`, 3 Mo) : il reconnaît le style
(bohème, industriel, minimaliste, contemporain, scandinave) et le type de pièce (salle de bain, chambre,
cuisine, salon) d'une photo d'inspiration, hors ligne.

- Données : « Pinterest Interior Design Images and Metadata » (4 139 images, découpage train / val / test fourni).
  Les images ne sont pas dans ce dépôt.
- Base : MobileNetV2 pré-entraîné sur ImageNet (poids Keras d'origine, Apache 2.0), deux têtes (style, pièce).
- Étapes : `train.py` (têtes sur caractéristiques figées, 4 vues par image), puis `finetune.py`
  (derniers blocs réglés, augmentations), conversion TensorFlow Lite avec quantification dynamique.
- Résultats sur les 828 images de test (moyenne image + reflet, comme dans l'appli) :
  style 57,5 % (bon style parmi les deux premiers : 78,6 %), type de pièce 71,4 %.
  Les étiquettes du jeu de données sont bruitées (beaucoup de salons étiquetés « chambre » et l'inverse),
  ce qui plafonne les scores.
