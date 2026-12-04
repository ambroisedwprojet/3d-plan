---
description: Livrer une nouvelle version de l'APK (version, README, commit, push, CI, vérification)
argument-hint: "[résumé de la version]"
---

Livre une nouvelle version de Plan 3D pour la tablette. Résumé fourni : $ARGUMENTS

1. Vérifie que tout compile et que les scénarios passent : `./gradlew testDebugUnitTest`. S'il y a un échec, corrige
   avant d'aller plus loin (ne livre jamais avec un scénario cassé).
2. Choisis le numéro : `gh run list --limit 1` donne le dernier run ; le prochain build sera N+1.
   Dans `app/build.gradle.kts`, mets `versionCode = N+1` et augmente `versionName` (0.x.0 pour une grosse version,
   0.x.y pour un correctif).
3. Mets à jour `README.md` (titre « Plan 3D — v0.x » et une ligne par nouveauté, en français) et la ligne
   « Dernière livraison » de `CLAUDE.md`.
4. Commit en français (`v0.x : résumé`, puis une liste à tirets), avec les lignes d'attribution habituelles, puis `git push`.
5. Attends la fin de la CI : `gh run watch` (ou `gh run list --limit 1` toutes les 30 s). Si le job `build` échoue,
   lis le journal (`gh run view --log-failed`), corrige, recommence.
6. Télécharge l'APK : `gh release download build-N --pattern "*.apk" --dir livraisons --clobber`.
7. Vérifie-le : `python tools/verify_apk.py livraisons/Plan3D-N.apk <2 ou 3 classes nouvelles>` — la clé doit être
   `8af5471a97d90195`.
8. Dis à Ambroise, en français et sans jargon : où est l'APK (`livraisons/Plan3D-N.apk`, ou la page Releases du dépôt),
   ce qui change pour lui, comment s'en servir, et les limites (pas essayé sur la tablette, etc.).
