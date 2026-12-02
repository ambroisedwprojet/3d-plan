package com.ambroise.plan3d.gl

import com.ambroise.plan3d.model.Outdoor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lumière d'un instant pour le mode cinéma : soleil (direction, couleur), ciel (haut, horizon),
 * ambiance (ciel et sol), lampes, brume, étoiles et lune, opacité des ombres.
 */
class Ambience(
    /** Vers le soleil (normalisé) ; y < 0 quand il est couché. */
    val sunDir: FloatArray,
    val sunCol: FloatArray,
    val skyAmb: FloatArray,
    val groundAmb: FloatArray,
    /** Lampes : 0 éteintes, 1 allumées. */
    val lamps: Float,
    val skyTop: FloatArray,
    val skyHorizon: FloatArray,
    val fogCol: FloatArray,
    val fog: Float,
    val stars: Float,
    val moonDir: FloatArray,
    /** Opacité des ombres portées (0 = aucune). */
    val shadow: Float,
    /** Hauteur du soleil (degrés) et azimut (depuis le nord, sens horaire). */
    val elevation: Float,
    val azimuth: Float
) {
    val sunIntensity: Float get() = (sunCol[0] + sunCol[1] + sunCol[2]) / 3f
}

object Sky {
    class Moment(val id: String, val label: String, val emoji: String)

    val moments = listOf(
        Moment("aube", "Aube", "🌄"), Moment("matin", "Matin", "🌅"), Moment("midi", "Midi", "☀️"),
        Moment("doree", "Heure dorée", "🌇"), Moment("crepuscule", "Crépuscule", "🌆"),
        Moment("bleue", "Heure bleue", "🌃"), Moment("nuit", "Nuit", "🌙")
    )

    val weathers = listOf("clair" to "☀️ Clair", "voile" to "🌤️ Voilé", "couvert" to "☁️ Couvert", "brume" to "🌫️ Brume")
    val lampModes = listOf("auto" to "💡 Lampes auto", "on" to "💡 Allumées", "off" to "Éteintes")
    val seasons = listOf(Triple("hiver", "❄️ Hiver", 12), Triple("printemps", "🌱 Printemps", 3), Triple("ete", "☀️ Été", 6), Triple("automne", "🍂 Automne", 9))

    /** Heure (légale) d'un moment de la journée, le 21 du mois. */
    fun hourOf(moment: String, lat: Float, lon: Float, month: Int): Float {
        val rs = Outdoor.sunriseSunset(lat, lon, month, 21)
        val rise = rs?.first ?: 7f
        val set = rs?.second ?: 19f
        val noon = (rise + set) / 2f
        return when (moment) {
            "aube" -> rise - 0.35f
            "matin" -> rise + 1.6f
            "midi" -> noon
            "doree" -> set - 0.9f
            "crepuscule" -> set + 0.1f
            "bleue" -> set + 0.55f
            else -> min(23.6f, set + 2.8f)
        }
    }

    private fun lerp(a: FloatArray, b: FloatArray, t: Float) = FloatArray(a.size) { a[it] + (b[it] - a[it]) * t }
    private fun scale(a: FloatArray, k: Float) = FloatArray(a.size) { a[it] * k }
    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private class Key(val elev: Float, val top: FloatArray, val hor: FloatArray, val amb: FloatArray, val ground: FloatArray, val sun: FloatArray)

    private val keys = listOf(
        Key(-16f, floatArrayOf(0.012f, 0.016f, 0.04f), floatArrayOf(0.035f, 0.05f, 0.1f), floatArrayOf(0.05f, 0.06f, 0.11f), floatArrayOf(0.02f, 0.02f, 0.03f), floatArrayOf(0f, 0f, 0f)),
        Key(-8f, floatArrayOf(0.05f, 0.08f, 0.22f), floatArrayOf(0.2f, 0.27f, 0.46f), floatArrayOf(0.11f, 0.14f, 0.25f), floatArrayOf(0.04f, 0.045f, 0.07f), floatArrayOf(0f, 0f, 0f)),
        Key(-2f, floatArrayOf(0.2f, 0.22f, 0.45f), floatArrayOf(0.95f, 0.52f, 0.34f), floatArrayOf(0.27f, 0.22f, 0.28f), floatArrayOf(0.1f, 0.08f, 0.08f), floatArrayOf(0.24f, 0.1f, 0.04f)),
        Key(5f, floatArrayOf(0.32f, 0.45f, 0.72f), floatArrayOf(1.0f, 0.74f, 0.48f), floatArrayOf(0.44f, 0.38f, 0.37f), floatArrayOf(0.21f, 0.17f, 0.13f), floatArrayOf(0.66f, 0.44f, 0.24f)),
        Key(16f, floatArrayOf(0.3f, 0.54f, 0.86f), floatArrayOf(0.76f, 0.85f, 0.94f), floatArrayOf(0.5f, 0.53f, 0.58f), floatArrayOf(0.24f, 0.22f, 0.2f), floatArrayOf(0.62f, 0.6f, 0.57f))
    )

    /**
     * Lumière pour un soleil à [az]° (depuis le nord) et [elev]° de hauteur, avec le nord du plan à [north]°,
     * la météo et le mode des lampes (« auto » : allumées à la tombée du jour).
     */
    fun ambience(az: Float, elev: Float, north: Float, weather: String = "clair", lampMode: String = "auto"): Ambience {
        val e = elev
        var i = 0
        while (i < keys.size - 1 && e > keys[i + 1].elev) i++
        val k0 = keys[i]
        val k1 = keys[min(i + 1, keys.size - 1)]
        val t = if (k1 === k0) 0f else ((e - k0.elev) / (k1.elev - k0.elev)).coerceIn(0f, 1f)
        var top = lerp(k0.top, k1.top, t)
        var hor = lerp(k0.hor, k1.hor, t)
        var amb = lerp(k0.amb, k1.amb, t)
        var ground = lerp(k0.ground, k1.ground, t)
        var sun = lerp(k0.sun, k1.sun, t)
        if (e < keys.first().elev) { top = keys.first().top; hor = keys.first().hor; amb = keys.first().amb; ground = keys.first().ground; sun = floatArrayOf(0f, 0f, 0f) }
        if (e <= -3f) sun = floatArrayOf(0f, 0f, 0f) else if (e < 0f) sun = scale(sun, smooth(-3f, 0f, e))
        val day = smooth(-6f, 10f, e)
        var fog = 0.0035f
        var stars = smooth(-7f, -14f, e)
        var shadow = 0.32f * smooth(0f, 6f, e)
        fun gray(c: FloatArray, k: Float): FloatArray { val g = (c[0] + c[1] + c[2]) / 3f; return FloatArray(3) { c[it] + (g - c[it]) * k } }
        when (weather) {
            "voile" -> { sun = scale(sun, 0.6f); amb = scale(amb, 1.1f); top = gray(top, 0.35f); fog = 0.008f; stars *= 0.4f; shadow *= 0.6f }
            "couvert" -> {
                sun = scale(sun, 0.12f); amb = scale(gray(amb, 0.7f), 1.25f); ground = scale(ground, 1.1f)
                val g = 0.2f + 0.5f * day
                top = floatArrayOf(g * 0.95f, g, g * 1.05f); hor = floatArrayOf(g * 1.15f, g * 1.17f, g * 1.2f)
                fog = 0.012f; stars = 0f; shadow *= 0.15f
            }
            "brume" -> {
                sun = scale(sun, 0.45f); amb = scale(amb, 1.08f)
                hor = lerp(hor, floatArrayOf(0.85f, 0.86f, 0.88f), 0.5f * day)
                top = lerp(top, hor, 0.45f)
                fog = 0.065f; stars = 0f; shadow *= 0.4f
            }
        }
        val lamps = when (lampMode) { "on" -> 1f; "off" -> 0f; else -> 1f - smooth(-3f, if (weather == "couvert") 10f else 5f, e) }
        val sd = Outdoor.sunDirection(north, az, elev)
        val m = Outdoor.sunDirection(north, (az + 180f) % 360f, 32f)
        val fogCol = lerp(hor, top, 0.2f)
        return Ambience(norm(sd), sun, amb, ground, lamps, top, hor, fogCol, fog, stars, norm(m), shadow, elev, az)
    }

    private fun norm(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-6f)
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    /** Lumière à l'heure [hour] du 21 du mois [month], pour le lieu et le nord du projet. */
    fun at(lat: Float, lon: Float, month: Int, hour: Float, north: Float, weather: String = "clair", lampMode: String = "auto"): Ambience {
        val s = Outdoor.sun(lat, lon, month, 21, hour)
        return ambience(s[0], s[1], north, weather, lampMode)
    }

    /** Texte court : « 18 h 45 · soleil à 12° à l'ouest ». */
    fun describe(hour: Float, a: Ambience): String {
        val dir = Outdoor.compass(a.azimuth)
        val vers = if (dir.startsWith("e") || dir.startsWith("o")) "vers l'$dir" else "vers le $dir"
        return Outdoor.hhmm(hour) + if (a.elevation > 0f) " · soleil à ${a.elevation.toInt()}° $vers" else " · soleil couché"
    }

    @Suppress("unused")
    private fun maxOf3(a: FloatArray) = max(a[0], max(a[1], a[2]))
}
