package com.ambroise.plan3d.model

import kotlin.math.cos
import kotlin.math.sin

/** Où est fixé l'élément. */
enum class Mount { WALL, CEILING, FLOOR }

/** Comment on le scanne : 1 point, 2 coins opposés sur une surface, 3 points au sol, 2 points au plafond. */
enum class Capture { POINT, RECT, FOOTPRINT, LINE }

data class FixtureType(
    val id: String,
    val label: String,
    val emoji: String,
    val group: String,
    val mount: Mount,
    val capture: Capture,
    val w: Float,
    val h: Float,
    val d: Float,
    val z: Float,
    val color: Int
)

/**
 * Élément technique ou mural (prise, radiateur, poutre…).
 * (x, y) = point d'ancrage dans le plan (sur la face du mur, au sol ou au plafond),
 * z = hauteur du centre au-dessus du sol, rotation = direction vers laquelle il est tourné
 * (même convention que les meubles : l'avant local +y regarde dans la pièce).
 */
class Fixture(
    val id: Long,
    var type: String,
    var x: Float,
    var y: Float,
    var z: Float,
    var w: Float,
    var h: Float,
    var d: Float,
    var rotation: Float,
    var mount: Mount,
    var photo: String? = null
) {
    val pos: Vec2 get() = Vec2(x, y)

    fun localToPlan(lx: Float, ly: Float): Vec2 {
        val r = Math.toRadians(rotation.toDouble()).toFloat()
        val c = cos(r)
        val s = sin(r)
        return Vec2(x + lx * c - ly * s, y + lx * s + ly * c)
    }

    /** Emprise au sol (pour le plan et les alertes). */
    fun footprint(): List<Vec2> = when (mount) {
        Mount.WALL -> listOf(localToPlan(-w / 2f, 0f), localToPlan(w / 2f, 0f), localToPlan(w / 2f, d), localToPlan(-w / 2f, d))
        else -> listOf(localToPlan(-w / 2f, -d / 2f), localToPlan(w / 2f, -d / 2f), localToPlan(w / 2f, d / 2f), localToPlan(-w / 2f, d / 2f))
    }

    fun copy(newId: Long = id) = Fixture(newId, type, x, y, z, w, h, d, rotation, mount, photo)
}

object FixtureCatalog {
    private fun c(v: Long): Int = v.toInt()

    val types: List<FixtureType> = listOf(
        FixtureType("prise", "Prise électrique", "🔌", "Électricité", Mount.WALL, Capture.POINT, 0.08f, 0.08f, 0.015f, 0.25f, c(0xFFF4F2EE)),
        FixtureType("interrupteur", "Interrupteur", "🔘", "Électricité", Mount.WALL, Capture.POINT, 0.08f, 0.08f, 0.015f, 1.10f, c(0xFFF4F2EE)),
        FixtureType("reseau", "Prise réseau / TV", "🌐", "Électricité", Mount.WALL, Capture.POINT, 0.08f, 0.08f, 0.015f, 0.25f, c(0xFFE8EEF6)),
        FixtureType("plafonnier", "Plafonnier", "💡", "Électricité", Mount.CEILING, Capture.POINT, 0.35f, 0.08f, 0.35f, 2.46f, c(0xFFFFF4D6)),
        FixtureType("spot", "Spot", "🔦", "Électricité", Mount.CEILING, Capture.POINT, 0.09f, 0.05f, 0.09f, 2.47f, c(0xFFEDEDED)),
        FixtureType("tableau_elec", "Tableau électrique", "⚡", "Électricité", Mount.WALL, Capture.RECT, 0.5f, 0.6f, 0.12f, 1.3f, c(0xFFD9D9D6)),
        FixtureType("radiateur", "Radiateur", "♨️", "Chauffage et eau", Mount.WALL, Capture.RECT, 0.8f, 0.6f, 0.1f, 0.45f, c(0xFFF7F7F5)),
        FixtureType("eau_arrivee", "Arrivée d'eau", "🚰", "Chauffage et eau", Mount.WALL, Capture.POINT, 0.06f, 0.06f, 0.08f, 0.5f, c(0xFF9FB8C8)),
        FixtureType("eau_evac", "Évacuation", "🕳️", "Chauffage et eau", Mount.WALL, Capture.POINT, 0.1f, 0.1f, 0.08f, 0.4f, c(0xFF6D6D6D)),
        FixtureType("thermostat", "Thermostat", "🌡️", "Chauffage et eau", Mount.WALL, Capture.POINT, 0.09f, 0.09f, 0.025f, 1.5f, c(0xFFF4F2EE)),
        FixtureType("chaudiere", "Chaudière", "🔥", "Chauffage et eau", Mount.WALL, Capture.RECT, 0.45f, 0.7f, 0.35f, 1.5f, c(0xFFF2F2F0)),
        FixtureType("ballon", "Ballon d'eau chaude", "🛢️", "Chauffage et eau", Mount.WALL, Capture.RECT, 0.55f, 1.4f, 0.55f, 1.2f, c(0xFFF2F2F0)),
        FixtureType("poteau", "Poteau / coffrage", "🏛️", "Structure", Mount.FLOOR, Capture.FOOTPRINT, 0.3f, 2.5f, 0.3f, 1.25f, c(0xFFE6E1DA)),
        FixtureType("poutre", "Poutre", "🪵", "Structure", Mount.CEILING, Capture.LINE, 2.0f, 0.25f, 0.2f, 2.375f, c(0xFFB48A60)),
        FixtureType("niche", "Niche", "⬜", "Structure", Mount.WALL, Capture.RECT, 0.6f, 0.8f, 0.3f, 1.2f, c(0xFF8E857B)),
        FixtureType("vmc", "Bouche VMC", "🌀", "Structure", Mount.CEILING, Capture.POINT, 0.15f, 0.03f, 0.15f, 2.485f, c(0xFFE0E0E0)),
        FixtureType("detecteur", "Détecteur de fumée", "🚨", "Structure", Mount.CEILING, Capture.POINT, 0.1f, 0.04f, 0.1f, 2.48f, c(0xFFF7F7F7)),
        FixtureType("cadre", "Tableau / cadre", "🖼️", "Déco murale", Mount.WALL, Capture.RECT, 0.6f, 0.45f, 0.03f, 1.5f, c(0xFF6E5B8C)),
        FixtureType("etagere_murale", "Étagère murale", "📏", "Déco murale", Mount.WALL, Capture.RECT, 0.8f, 0.03f, 0.25f, 1.4f, c(0xFFC9A27E)),
        FixtureType("tv_murale", "TV murale", "📺", "Déco murale", Mount.WALL, Capture.RECT, 1.23f, 0.71f, 0.05f, 1.2f, c(0xFF151515))
    )

    val groups: List<String> = types.map { it.group }.distinct()

    fun byId(id: String): FixtureType = types.firstOrNull { it.id == id } ?: types[0]

    /** Éléments qu'un meuble ne doit pas cacher. */
    val mustStayFree = setOf("prise", "interrupteur", "reseau", "tableau_elec", "radiateur", "eau_arrivee", "eau_evac", "thermostat", "chaudiere", "ballon")

    private val DARK = c(0xFF3A3632)
    private val METAL = c(0xFFB8BCC0)

    /**
     * Pièces 3D dans le repère de l'élément : x = largeur, y = hauteur relative au centre (z),
     * z = profondeur (0 = mur, +d = vers la pièce) pour un élément mural ; centré pour le reste.
     */
    fun parts(f: Fixture): List<Part> {
        val out = ArrayList<Part>()
        val t = byId(f.type)
        val w = f.w
        val h = f.h
        val d = f.d
        fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int, alpha: Float = 1f) {
            val sx = kotlin.math.abs(x1 - x0)
            val sy = kotlin.math.abs(y1 - y0)
            val sz = kotlin.math.abs(z1 - z0)
            if (sx < 1e-4f || sy < 1e-4f || sz < 1e-4f) return
            out.add(Part((x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f, sx, sy, sz, color, alpha))
        }
        val hw = w / 2f
        val hh = h / 2f
        when (f.type) {
            "prise" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-0.018f, -0.008f, -0.006f, 0.006f, d, d + 0.002f, DARK)
                box(0.008f, 0.018f, -0.006f, 0.006f, d, d + 0.002f, DARK)
            }
            "interrupteur" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-0.025f, 0.025f, -0.025f, 0.025f, d, d + 0.006f, c(0xFFE6E4E0))
            }
            "reseau" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-0.015f, 0.015f, -0.012f, 0.012f, d, d + 0.002f, c(0xFF35506B))
            }
            "plafonnier" -> {
                box(-0.04f, 0.04f, hh - 0.02f, hh, -0.04f, 0.04f, DARK)
                box(-hw, hw, -hh, hh - 0.02f, -d / 2f, d / 2f, t.color)
            }
            "spot", "detecteur", "vmc" -> {
                box(-hw, hw, -hh, hh, -d / 2f, d / 2f, t.color)
                if (f.type == "vmc") box(-hw * 0.6f, hw * 0.6f, -hh - 0.002f, -hh, -d * 0.3f, d * 0.3f, c(0xFF9A9A9A))
                if (f.type == "detecteur") box(-0.008f, 0.008f, -hh - 0.003f, -hh, -0.008f, 0.008f, c(0xFFD03A2F))
            }
            "radiateur" -> {
                val fins = maxOf(3, (w / 0.06f).toInt())
                val fw = w / fins
                for (i in 0 until fins) {
                    val x0 = -hw + i * fw
                    box(x0 + 0.004f, x0 + fw - 0.004f, -hh, hh, 0.02f, d, t.color)
                }
                box(-hw, hw, hh - 0.04f, hh - 0.01f, 0.01f, d * 0.6f, t.color)
                box(-hw, hw, -hh + 0.01f, -hh + 0.04f, 0.01f, d * 0.6f, t.color)
                box(hw - 0.03f, hw - 0.01f, -hh - 0.05f, -hh, d * 0.4f, d * 0.6f, METAL)
            }
            "eau_arrivee" -> {
                box(-0.012f, 0.012f, -0.012f, 0.012f, 0f, d, METAL)
                box(-hw, hw, -0.015f, 0.015f, d - 0.02f, d, c(0xFF2F6FB0))
            }
            "eau_evac" -> {
                box(-hw, hw, -hh, hh, 0f, d * 0.4f, c(0xFFDADADA))
                box(-hw * 0.6f, hw * 0.6f, -hh * 0.6f, hh * 0.6f, 0f, d, t.color)
            }
            "thermostat" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-0.025f, 0.025f, 0f, 0.025f, d, d + 0.002f, c(0xFF2B2B2B))
            }
            "tableau_elec" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-hw + 0.02f, hw - 0.02f, -hh + 0.02f, hh - 0.02f, d, d + 0.005f, c(0xFFC4C4C0))
            }
            "chaudiere", "ballon" -> {
                box(-hw, hw, -hh, hh, 0f, d, t.color)
                box(-hw * 0.5f, hw * 0.5f, -hh * 0.2f, hh * 0.1f, d, d + 0.004f, c(0xFF5A6670))
                box(-hw * 0.6f, -hw * 0.4f, -hh - 0.12f, -hh, d * 0.4f, d * 0.55f, METAL)
                box(hw * 0.4f, hw * 0.6f, -hh - 0.12f, -hh, d * 0.4f, d * 0.55f, METAL)
            }
            "niche" -> box(-hw, hw, -hh, hh, 0f, 0.012f, t.color)
            "cadre" -> {
                box(-hw, hw, -hh, hh, 0f, d, DARK)
                box(-hw + 0.03f, hw - 0.03f, -hh + 0.03f, hh - 0.03f, d, d + 0.002f, t.color)
            }
            "etagere_murale" -> box(-hw, hw, -hh, hh, 0f, d, t.color)
            "tv_murale" -> {
                box(-hw, hw, -hh, hh, 0.01f, d, t.color)
                box(-hw + 0.01f, hw - 0.01f, -hh + 0.01f, hh - 0.01f, d, d + 0.002f, c(0xFF222833))
            }
            "poteau" -> box(-hw, hw, -hh, hh, -d / 2f, d / 2f, t.color)
            "poutre" -> box(-hw, hw, -hh, hh, -d / 2f, d / 2f, t.color)
            else -> box(-hw, hw, -hh, hh, 0f, d, t.color)
        }
        return out
    }
}
