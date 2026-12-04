package com.ambroise.plan3d.scenarios.t13

import com.ambroise.plan3d.gl.*
import com.ambroise.plan3d.model.*
import kotlin.math.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun shade(a: Ambience, base: FloatArray, n: FloatArray, lamps: Float = 0f): FloatArray {
    val hemi = 0.5f + 0.5f * n[1]
    val diff = max(0f, n[0] * a.sunDir[0] + n[1] * a.sunDir[1] + n[2] * a.sunDir[2])
    return FloatArray(3) { (base[it] * (a.groundAmb[it] + (a.skyAmb[it] - a.groundAmb[it]) * hemi + a.sunCol[it] * diff + lamps * a.lamps)).coerceIn(0f, 1f) }
}
fun rgb(c: FloatArray) = ((c[0] * 255).toInt().coerceIn(0, 255) shl 16) or ((c[1] * 255).toInt().coerceIn(0, 255) shl 8) or (c[2] * 255).toInt().coerceIn(0, 255)

fun main() {
    val lat = 48.85f; val lon = 2.35f
    val hours = Sky.moments.map { Sky.hourOf(it.id, lat, lon, 6) }
    println("   juin : " + Sky.moments.zip(hours).joinToString { "${it.first.label} ${Outdoor.hhmm(it.second)}" })
    check("moments dans l'ordre", hours.zipWithNext().all { it.first < it.second })
    val noon = Sky.at(lat, lon, 6, hours[2], 0f)
    val night = Sky.at(lat, lon, 6, hours[6], 0f)
    val golden = Sky.at(lat, lon, 6, hours[3], 0f)
    val dusk = Sky.at(lat, lon, 6, hours[4], 0f)
    println("   midi : soleil ${noon.elevation.toInt()}° · ${Sky.describe(hours[2], noon)}")
    println("   heure dorée : ${Sky.describe(hours[3], golden)}")
    check("midi : soleil haut, lampes éteintes, pas d'étoiles", noon.elevation > 55f && noon.lamps < 0.05f && noon.stars < 0.01f && noon.shadow > 0.25f)
    check("nuit : pas de soleil, lampes, étoiles", night.sunIntensity < 0.001f && night.lamps > 0.95f && night.stars > 0.5f)
    check("heure dorée : soleil chaud (rouge > bleu)", golden.sunCol[0] > golden.sunCol[2] * 1.3f)
    check("crépuscule : lampes qui s'allument", dusk.lamps > 0.4f)
    val ov = Sky.at(lat, lon, 6, hours[2], 0f, "couvert")
    check("couvert : ombres très légères, soleil faible", ov.shadow < 0.06f && ov.sunIntensity < noon.sunIntensity * 0.2f)
    val fog = Sky.at(lat, lon, 6, hours[1], 0f, "brume")
    check("brume : brouillard dense", fog.fog > 0.05f)
    // nord : tourner le plan de 90° tourne la direction du soleil
    val a0 = Sky.at(lat, lon, 6, 15f, 0f); val a90 = Sky.at(lat, lon, 6, 15f, 90f)
    val ang0 = atan2(a0.sunDir[0], -a0.sunDir[2]); val ang90 = atan2(a90.sunDir[0], -a90.sunDir[2])
    val dAng = Math.toDegrees(((ang90 - ang0 + 3 * PI) % (2 * PI) - PI).toDouble())
    check("nord tourné de 90° → soleil tourné de 90° (${dAng.toInt()}°)", abs(abs(dAng) - 90) < 1)
    // hiver : soleil plus bas à midi
    val w = Sky.at(lat, lon, 12, Sky.hourOf("midi", lat, lon, 12), 0f)
    check("hiver : soleil plus bas (${w.elevation.toInt()}° contre ${noon.elevation.toInt()}°)", w.elevation < noon.elevation - 30f)
    // nuancier : chaque moment, ciel + mur blanc + sol bois + lampe
    val W = 7 * 140; val H = 300
    // nuancier calculé en mémoire (les classes d'image de Java ne sont pas disponibles avec android.jar)
    val img = IntArray(W * H)
    fun IntArray.setRGB(x: Int, y: Int, c: Int) { this[y * W + x] = c }
    for ((k, m) in Sky.moments.withIndex()) {
        val a = Sky.at(lat, lon, 6, hours[k], 0f)
        for (y in 0 until 150) for (x in 0 until 140) {
            val t = 1f - y / 150f
            val c = FloatArray(3) { a.skyHorizon[it] + (a.skyTop[it] - a.skyHorizon[it]) * sqrt(t) }
            img.setRGB(k * 140 + x, y, rgb(c))
        }
        val wall = shade(a, floatArrayOf(0.94f, 0.92f, 0.88f), floatArrayOf(0.6f, 0f, 0.8f), 0.3f)
        val floor = shade(a, floatArrayOf(0.72f, 0.55f, 0.38f), floatArrayOf(0f, 1f, 0f), 0.3f)
        for (y in 150 until 230) for (x in 0 until 140) img.setRGB(k * 140 + x, y, rgb(wall))
        for (y in 230 until H) for (x in 0 until 140) img.setRGB(k * 140 + x, y, rgb(floor))
    }
    check("nuancier calculé", img.any { it != 0 })
    println(if (fails == 0) "TOUS LES TESTS LUMIÈRE PASSENT" else "$fails ÉCHEC(S)")
}
