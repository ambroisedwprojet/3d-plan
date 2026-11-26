package com.ambroise.plan3d.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Une pièce 3D d'un meuble, dans le repère local du meuble :
 * x = largeur (-w/2..w/2), y = hauteur (0..h), z = profondeur (-d/2 = dos, +d/2 = face).
 */
data class Part(
    val cx: Float, val cy: Float, val cz: Float,
    val sx: Float, val sy: Float, val sz: Float,
    val color: Int, val alpha: Float = 1f
)

data class FurnitureType(
    val id: String,
    val label: String,
    val emoji: String,
    val category: String,
    val w: Float,
    val d: Float,
    val h: Float,
    val color: Int,
    val color2: Int,
    val elevation: Float = 0f
)

object FurnitureCatalog {
    private fun c(v: Long): Int = v.toInt()

    val DARK = c(0xFF2E2B28)
    val METAL = c(0xFF9A9A9A)
    val WHITE = c(0xFFF4F2EE)
    val WOOD = c(0xFFB98A5E)
    val WOOD_LIGHT = c(0xFFD7B48C)
    val GREEN = c(0xFF4E7A4A)
    val GREEN2 = c(0xFF638F55)

    val types: List<FurnitureType> = listOf(
        FurnitureType("canape", "Canapé", "🛋️", "Salon", 2.1f, 0.92f, 0.85f, c(0xFF8C9AA3), c(0xFFA9B5BC)),
        FurnitureType("fauteuil", "Fauteuil", "💺", "Salon", 0.85f, 0.85f, 0.85f, c(0xFFC2A27C), c(0xFFD9C2A3)),
        FurnitureType("table_basse", "Table basse", "☕", "Salon", 1.1f, 0.6f, 0.42f, WOOD, DARK),
        FurnitureType("meuble_tv", "Meuble TV", "🗄️", "Salon", 1.6f, 0.42f, 0.5f, WOOD_LIGHT, WHITE),
        FurnitureType("tv", "Télévision", "📺", "Salon", 1.23f, 0.25f, 0.78f, c(0xFF151515), DARK, 0.5f),
        FurnitureType("tapis", "Tapis", "🟫", "Salon", 2.0f, 1.4f, 0.012f, c(0xFFD8CBB5), c(0xFFA88F6E)),
        FurnitureType("lit", "Lit double", "🛏️", "Chambre", 1.6f, 2.05f, 1.0f, WOOD_LIGHT, c(0xFFB9C7CF)),
        FurnitureType("lit_simple", "Lit simple", "🛏️", "Chambre", 0.9f, 2.0f, 0.9f, WOOD_LIGHT, c(0xFFCFD8C4)),
        FurnitureType("chevet", "Table de chevet", "🕯️", "Chambre", 0.45f, 0.4f, 0.5f, WOOD_LIGHT, WHITE),
        FurnitureType("armoire", "Armoire", "🚪", "Rangement", 1.2f, 0.6f, 2.1f, WHITE, c(0xFFE9E5DE)),
        FurnitureType("commode", "Commode", "🧺", "Rangement", 1.0f, 0.5f, 0.85f, WOOD, WOOD_LIGHT),
        FurnitureType("bibliotheque", "Bibliothèque", "📚", "Rangement", 0.9f, 0.35f, 1.9f, WOOD_LIGHT, WOOD),
        FurnitureType("table", "Table à manger", "🍽️", "Repas", 1.6f, 0.9f, 0.75f, WOOD, DARK),
        FurnitureType("chaise", "Chaise", "🪑", "Repas", 0.45f, 0.52f, 0.9f, WOOD_LIGHT, DARK),
        FurnitureType("bureau", "Bureau", "💻", "Bureau", 1.4f, 0.7f, 0.75f, WHITE, WOOD_LIGHT),
        FurnitureType("cuisine", "Meubles de cuisine", "🍳", "Cuisine", 2.4f, 0.62f, 0.92f, c(0xFF5D5A55), WHITE),
        FurnitureType("frigo", "Réfrigérateur", "🧊", "Cuisine", 0.6f, 0.66f, 1.85f, c(0xFFE4E6E8), METAL),
        FurnitureType("lampadaire", "Lampadaire", "💡", "Déco", 0.38f, 0.38f, 1.65f, DARK, c(0xFFF3E6C8)),
        FurnitureType("plante", "Plante", "🪴", "Déco", 0.5f, 0.5f, 1.2f, c(0xFFC0714A), GREEN)
    )

    val categories: List<String> = types.map { it.category }.distinct()

    fun byId(id: String): FurnitureType = types.firstOrNull { it.id == id } ?: types[0]

    private class PB(val w: Float, val d: Float, val h: Float) {
        val list = ArrayList<Part>()
        val left get() = -w / 2f
        val right get() = w / 2f
        val back get() = -d / 2f
        val front get() = d / 2f

        fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, color: Int, alpha: Float = 1f) {
            val sx = abs(x1 - x0)
            val sy = abs(y1 - y0)
            val sz = abs(z1 - z0)
            if (sx < 1e-4f || sy < 1e-4f || sz < 1e-4f) return
            list.add(Part((x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f, sx, sy, sz, color, alpha))
        }

        fun legs(inset: Float, size: Float, y0: Float, y1: Float, color: Int) {
            val xs = floatArrayOf(left + inset, right - inset)
            val zs = floatArrayOf(back + inset, front - inset)
            for (x in xs) for (z in zs) box(x - size / 2f, x + size / 2f, y0, y1, z - size / 2f, z + size / 2f, color)
        }
    }

    /** Découpe un meuble en pièces 3D (toutes recalculées à partir de ses dimensions). */
    fun parts(f: Furniture): List<Part> {
        val b = PB(f.w, f.d, f.h)
        val w = f.w
        val d = f.d
        val h = f.h
        val c1 = f.color
        val c2 = f.color2
        with(b) {
            when (f.type) {
                "canape", "fauteuil" -> {
                    val leg = 0.06f
                    val seatTop = min(0.44f, h * 0.55f)
                    val armW = min(0.2f, w * 0.15f)
                    val backD = min(0.22f, d * 0.25f)
                    val armH = min(h, 0.66f)
                    legs(0.06f, 0.05f, 0f, leg, DARK)
                    box(left, right, leg, seatTop - 0.1f, back, front, c1)
                    box(left, right, leg, h, back, back + backD, c1)
                    box(left, left + armW, leg, armH, back, front, c1)
                    box(right - armW, right, leg, armH, back, front, c1)
                    val inner = w - 2f * armW
                    val n = if (inner > 1.5f) 3 else if (inner > 0.95f) 2 else 1
                    val cw = inner / n
                    for (i in 0 until n) {
                        val x0 = left + armW + i * cw
                        box(x0 + 0.01f, x0 + cw - 0.01f, seatTop - 0.1f, seatTop, back + backD, front - 0.02f, c2)
                        box(x0 + 0.02f, x0 + cw - 0.02f, seatTop, min(h - 0.04f, seatTop + 0.36f), back + backD, back + backD + 0.14f, c2)
                    }
                }
                "lit", "lit_simple" -> {
                    legs(0.08f, 0.06f, 0f, 0.1f, DARK)
                    box(left, right, 0.1f, 0.32f, back + 0.06f, front, c1)
                    box(left + 0.02f, right - 0.02f, 0.32f, 0.54f, back + 0.08f, front - 0.02f, WHITE)
                    box(left, right, 0f, h, back, back + 0.06f, c1)
                    val pillows = if (w > 1.2f) 2 else 1
                    val pw = (w - 0.2f) / pillows
                    for (i in 0 until pillows) {
                        val x0 = left + 0.1f + i * pw
                        box(x0 + 0.03f, x0 + pw - 0.03f, 0.54f, 0.66f, back + 0.12f, back + 0.5f, WHITE)
                    }
                    box(left + 0.01f, right - 0.01f, 0.5f, 0.6f, back + 0.6f, front + 0.01f, c2)
                }
                "table" -> {
                    box(left, right, h - 0.04f, h, back, front, c1)
                    legs(0.07f, 0.06f, 0f, h - 0.04f, c2)
                }
                "table_basse" -> {
                    box(left, right, h - 0.04f, h, back, front, c1)
                    box(left + 0.05f, right - 0.05f, 0.1f, 0.13f, back + 0.05f, front - 0.05f, c1)
                    legs(0.04f, 0.04f, 0f, h - 0.04f, c2)
                }
                "chaise" -> {
                    val seat = min(0.45f, h * 0.5f)
                    legs(0.03f, 0.035f, 0f, seat - 0.03f, c2)
                    box(left, right, seat - 0.03f, seat + 0.02f, back, front, c1)
                    box(left + 0.01f, right - 0.01f, seat + 0.02f, h, back, back + 0.035f, c1)
                }
                "bureau" -> {
                    box(left, right, h - 0.035f, h, back, front, c1)
                    val bw = min(0.42f, w * 0.35f)
                    box(left, left + bw, 0f, h - 0.035f, back, front - 0.01f, c2)
                    for (i in 0 until 3) {
                        val y0 = 0.02f + i * (h - 0.06f) / 3f
                        box(left + 0.015f, left + bw - 0.015f, y0 + 0.01f, y0 + (h - 0.06f) / 3f - 0.01f, front - 0.01f, front, c1)
                    }
                    box(right - 0.03f, right, 0f, h - 0.035f, back, front, c2)
                    box(left + bw, right - 0.03f, h - 0.25f, h - 0.035f, back, back + 0.02f, c2)
                }
                "armoire" -> {
                    box(left + 0.02f, right - 0.02f, 0f, 0.06f, back + 0.02f, front - 0.04f, DARK)
                    box(left, right, 0.06f, h, back, front - 0.02f, c1)
                    val n = if (w > 1.5f) 3 else if (w > 0.7f) 2 else 1
                    val dw = w / n
                    for (i in 0 until n) {
                        val x0 = left + i * dw
                        box(x0 + 0.004f, x0 + dw - 0.004f, 0.07f, h - 0.01f, front - 0.02f, front, c2)
                        val hx = if (i % 2 == 0) x0 + dw - 0.06f else x0 + 0.06f
                        box(hx - 0.01f, hx + 0.01f, h * 0.42f, h * 0.58f, front, front + 0.025f, METAL)
                    }
                }
                "commode", "chevet" -> {
                    val legH = 0.08f
                    legs(0.04f, 0.035f, 0f, legH, DARK)
                    box(left, right, legH, h, back, front - 0.015f, c1)
                    val n = if (f.type == "chevet") 2 else 3
                    val dh = (h - legH - 0.03f) / n
                    for (i in 0 until n) {
                        val y0 = legH + 0.015f + i * dh
                        box(left + 0.015f, right - 0.015f, y0 + 0.006f, y0 + dh - 0.006f, front - 0.015f, front, c2)
                        box(-0.06f, 0.06f, y0 + dh / 2f - 0.008f, y0 + dh / 2f + 0.008f, front, front + 0.02f, METAL)
                    }
                }
                "bibliotheque" -> {
                    val t = 0.022f
                    box(left, left + t, 0f, h, back, front, c1)
                    box(right - t, right, 0f, h, back, front, c1)
                    box(left + t, right - t, 0f, 0.06f, back, front, c1)
                    box(left + t, right - t, h - t, h, back, front, c1)
                    box(left + t, right - t, 0.06f, h - t, back, back + 0.01f, c2)
                    val shelves = max(2, ((h - 0.08f) / 0.36f).toInt())
                    val sh = (h - 0.06f - t) / shelves
                    val bookColors = intArrayOf(c(0xFF7A3E3E), c(0xFF35506B), c(0xFFC9A66B), c(0xFF4F6B4A), c(0xFFE0D6C6), c(0xFF8A6A8F))
                    for (i in 0 until shelves) {
                        val y0 = 0.06f + i * sh
                        if (i > 0) box(left + t, right - t, y0 - t / 2f, y0 + t / 2f, back + 0.01f, front, c1)
                        var x = left + t + 0.02f + (i % 3) * 0.04f
                        var k = i * 2
                        val end = right - t - 0.12f
                        while (x < end) {
                            val bw = 0.025f + (k % 4) * 0.008f
                            val bh = sh * (0.62f + (k % 3) * 0.1f)
                            box(x, x + bw, y0 + t / 2f, y0 + t / 2f + bh, back + 0.04f, front - 0.03f, bookColors[k % bookColors.size])
                            x += bw + 0.003f
                            k++
                            if (k % 9 == 0) x += 0.08f
                        }
                    }
                }
                "meuble_tv" -> {
                    legs(0.05f, 0.04f, 0f, 0.1f, DARK)
                    box(left, right, 0.1f, h, back, front - 0.015f, c1)
                    val n = if (w > 1.2f) 3 else 2
                    val dw = w / n
                    for (i in 0 until n) {
                        val x0 = left + i * dw
                        box(x0 + 0.006f, x0 + dw - 0.006f, 0.12f, h - 0.02f, front - 0.015f, front, c2)
                    }
                }
                "tv" -> {
                    val fw = min(0.4f, w * 0.35f)
                    box(-fw / 2f, fw / 2f, 0f, 0.02f, back + 0.02f, front - 0.02f, c2)
                    box(-0.03f, 0.03f, 0.02f, 0.1f, -0.02f, 0.02f, c2)
                    box(left, right, 0.1f, h, -0.03f, 0.03f, c1)
                }
                "cuisine" -> {
                    box(left + 0.02f, right - 0.02f, 0f, 0.1f, back, front - 0.06f, DARK)
                    box(left, right, 0.1f, h - 0.04f, back, front - 0.02f, c2)
                    val n = max(1, (w / 0.6f).toInt())
                    val dw = w / n
                    for (i in 0 until n) {
                        val x0 = left + i * dw
                        box(x0 + 0.004f, x0 + dw - 0.004f, 0.11f, h - 0.05f, front - 0.02f, front, c2)
                        box(x0 + dw / 2f - 0.08f, x0 + dw / 2f + 0.08f, h - 0.14f, h - 0.12f, front, front + 0.02f, METAL)
                    }
                    box(left, right, h - 0.04f, h, back, front + 0.01f, c1)
                    if (w > 1.0f) box(-0.3f, 0.3f, h, h + 0.004f, back + 0.12f, front - 0.1f, METAL)
                }
                "frigo" -> {
                    box(left, right, 0f, h, back, front - 0.03f, c1)
                    box(left + 0.005f, right - 0.005f, h * 0.62f + 0.005f, h - 0.005f, front - 0.03f, front, c1)
                    box(left + 0.005f, right - 0.005f, 0.005f, h * 0.62f - 0.005f, front - 0.03f, front, c1)
                    box(right - 0.07f, right - 0.05f, h * 0.66f, h * 0.86f, front, front + 0.03f, c2)
                    box(right - 0.07f, right - 0.05f, h * 0.38f, h * 0.58f, front, front + 0.03f, c2)
                }
                "tapis" -> {
                    box(left, right, 0f, h, back, front, c2)
                    val m = min(0.08f, min(w, d) * 0.08f)
                    box(left + m, right - m, 0f, h + 0.002f, back + m, front - m, c1)
                }
                "lampadaire" -> {
                    box(-0.15f, 0.15f, 0f, 0.03f, -0.15f, 0.15f, c1)
                    box(-0.015f, 0.015f, 0.03f, h - 0.3f, -0.015f, 0.015f, c1)
                    box(left + 0.02f, right - 0.02f, h - 0.32f, h, back + 0.02f, front - 0.02f, c2)
                }
                "plante" -> {
                    val pr = min(0.18f, w * 0.36f)
                    box(-pr, pr, 0f, 0.34f, -pr, pr, c1)
                    box(left, right, 0.34f, h * 0.62f, back, front, c2)
                    box(left * 0.8f, right * 0.7f, h * 0.58f, h * 0.84f, back * 0.7f, front * 0.85f, GREEN2)
                    box(left * 0.45f, right * 0.55f, h * 0.8f, h, back * 0.55f, front * 0.4f, c2)
                }
                else -> box(left, right, 0f, h, back, front, c1)
            }
        }
        return b.list
    }

    // Palettes proposées
    val wallColors = intArrayOf(
        c(0xFFF2EEE8), c(0xFFFAFAFA), c(0xFFD8CFC4), c(0xFFB7C4B0), c(0xFFC98B6B), c(0xFF2E3A4F),
        c(0xFF3F5A4A), c(0xFFD6A85C), c(0xFFE5C7C0), c(0xFF4A4A4A), c(0xFFBFD3E0), c(0xFFE3D5BF)
    )
    val floorColors = intArrayOf(
        c(0xFFC9A27E), c(0xFFA87B51), c(0xFF6E4B32), c(0xFFA3A19E), c(0xFFE8E6E1), c(0xFFD9D4CC),
        c(0xFF8E8173), c(0xFFB5654A)
    )
    val furnitureColors = intArrayOf(
        c(0xFFF4F2EE), c(0xFFD7B48C), c(0xFFB98A5E), c(0xFF6E4B32), c(0xFF2E2B28), c(0xFF8C9AA3),
        c(0xFFA9B5BC), c(0xFF35506B), c(0xFF4F6B4A), c(0xFF9CAF88), c(0xFFC98B6B), c(0xFF7A3E3E),
        c(0xFFE0C9A6), c(0xFFD8CBB5), c(0xFF9A9A9A), c(0xFFE5C7C0)
    )
}
