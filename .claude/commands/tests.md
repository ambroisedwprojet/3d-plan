---
description: Lancer les scénarios de vérification et expliquer les échecs
argument-hint: "[numéro de scénario, ex. 16]"
---

Lance les scénarios de vérification de Plan 3D.

- Si un numéro est donné ($ARGUMENTS), lance seulement celui-là :
  `./gradlew testDebugUnitTest --tests "*ScenarioTest.t$ARGUMENTS*"` (numéro sur deux chiffres : 03, 16…).
- Sinon, lance tout : `./gradlew testDebugUnitTest`.

En cas d'échec, ouvre le rapport `app/build/reports/tests/testDebugUnitTest/index.html` (ou relis la sortie : chaque
scénario affiche ses lignes `FAIL`), trouve la cause dans le code de l'appli (pas dans le test, sauf si le test est
clairement faux), corrige et relance. Résume en français : ce qui passait, ce qui cassait, ce qui a été corrigé.
