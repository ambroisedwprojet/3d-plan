package com.ambroise.plan3d.scenarios

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Scénarios de vérification (JVM, sans tablette). Chaque fichier Txx.kt est un petit programme qui affiche
 * « OK / FAIL » ligne par ligne et compte ses échecs dans `fails` ; ce test JUnit les lance un par un.
 * Lancer : ./gradlew testDebugUnitTest   (un seul : --tests "*ScenarioTest.t16*")
 */
class ScenarioTest {
    @Test fun t01_plan_murs_pieces_meubles() { com.ambroise.plan3d.scenarios.t01.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t01.fails) }
    @Test fun t02_prises_et_reseaux() { com.ambroise.plan3d.scenarios.t02.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t02.fails) }
    @Test fun t03_inspirations_palette_style() { com.ambroise.plan3d.scenarios.t03.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t03.fails) }
    @Test fun t04_catalogue_meubles() { com.ambroise.plan3d.scenarios.t04.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t04.fails) }
    @Test fun t05_exterieur() { com.ambroise.plan3d.scenarios.t05.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t05.fails) }
    @Test fun t06_niveaux() { com.ambroise.plan3d.scenarios.t06.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t06.fails) }
    @Test fun t07_piscine() { com.ambroise.plan3d.scenarios.t07.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t07.fails) }
    @Test fun t08_sol_perce_par_la_piscine() { com.ambroise.plan3d.scenarios.t08.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t08.fails) }
    @Test fun t09_photo_vers_modele_3d() { com.ambroise.plan3d.scenarios.t09.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t09.fails) }
    @Test fun t10_ameublement_des_pieces() { com.ambroise.plan3d.scenarios.t10.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t10.fails) }
    @Test fun t11_recherche_images_web() { com.ambroise.plan3d.scenarios.t11.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t11.fails) }
    @Test fun t12_equipements_piscine() { com.ambroise.plan3d.scenarios.t12.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t12.fails) }
    @Test fun t13_lumiere() { com.ambroise.plan3d.scenarios.t13.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t13.fails) }
    @Test fun t14_cinema() { com.ambroise.plan3d.scenarios.t14.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t14.fails) }
    @Test fun t15_acoustique_home_cinema() { com.ambroise.plan3d.scenarios.t15.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t15.fails) }
    @Test fun t16_generateur_et_visite() { com.ambroise.plan3d.scenarios.t16.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t16.fails) }
    @Test fun t17_escaliers_et_inspirations() { com.ambroise.plan3d.scenarios.t17.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t17.fails) }
    @Test fun t18_comprehension_du_texte() { com.ambroise.plan3d.scenarios.t18.main(); assertEquals("échecs", 0, com.ambroise.plan3d.scenarios.t18.fails) }
}
