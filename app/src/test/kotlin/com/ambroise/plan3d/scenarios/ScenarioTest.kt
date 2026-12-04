package com.ambroise.plan3d.scenarios

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Scénarios de vérification (JVM, sans tablette). Chaque fichier Txx.kt est un petit programme qui affiche
 * « OK / FAIL » ligne par ligne et compte ses échecs dans `fails` ; ce test JUnit les lance un par un.
 * Lancer : ./gradlew testDebugUnitTest   (un seul : --tests "*ScenarioTest.t16*")
 */
class ScenarioTest {
    @Test fun t01_plan_murs_pieces_meubles() { t01.main(); assertEquals("échecs", 0, t01.fails) }
    @Test fun t02_prises_et_reseaux() { t02.main(); assertEquals("échecs", 0, t02.fails) }
    @Test fun t03_inspirations_palette_style() { t03.main(); assertEquals("échecs", 0, t03.fails) }
    @Test fun t04_catalogue_meubles() { t04.main(); assertEquals("échecs", 0, t04.fails) }
    @Test fun t05_exterieur() { t05.main(); assertEquals("échecs", 0, t05.fails) }
    @Test fun t06_niveaux() { t06.main(); assertEquals("échecs", 0, t06.fails) }
    @Test fun t07_piscine() { t07.main(); assertEquals("échecs", 0, t07.fails) }
    @Test fun t08_sol_perce_par_la_piscine() { t08.main(); assertEquals("échecs", 0, t08.fails) }
    @Test fun t09_photo_vers_modele_3d() { t09.main(); assertEquals("échecs", 0, t09.fails) }
    @Test fun t10_ameublement_des_pieces() { t10.main(); assertEquals("échecs", 0, t10.fails) }
    @Test fun t11_recherche_images_web() { t11.main(); assertEquals("échecs", 0, t11.fails) }
    @Test fun t12_equipements_piscine() { t12.main(); assertEquals("échecs", 0, t12.fails) }
    @Test fun t13_lumiere() { t13.main(); assertEquals("échecs", 0, t13.fails) }
    @Test fun t14_cinema() { t14.main(); assertEquals("échecs", 0, t14.fails) }
    @Test fun t15_acoustique_home_cinema() { t15.main(); assertEquals("échecs", 0, t15.fails) }
    @Test fun t16_generateur_et_visite() { t16.main(); assertEquals("échecs", 0, t16.fails) }
    @Test fun t17_escaliers_et_inspirations() { t17.main(); assertEquals("échecs", 0, t17.fails) }
}
