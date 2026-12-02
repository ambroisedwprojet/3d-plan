package com.ambroise.plan3d.gl

import com.ambroise.plan3d.model.Pool
import com.ambroise.plan3d.model.Zone
import kotlin.math.sqrt

/**
 * Gestes pour poser, déplacer et retirer les équipements d'une piscine directement dans une vue 3D.
 * [ray] donne le rayon (origine, direction) sous un point de l'écran ; [onChange] est appelé à chaque
 * modification (final = vrai quand le doigt se lève : on peut enregistrer).
 */
class PoolEquipTouch(
    private val zone: () -> Zone?,
    private val ray: (Float, Float) -> Pair<FloatArray, FloatArray>,
    private val onChange: (final: Boolean) -> Unit,
    /** Appelé juste avant la première modification d'un geste (pour pouvoir annuler). */
    private val beforeChange: () -> Unit = {}
) {
    private var touched = false
    private fun touch() { if (!touched) { touched = true; beforeChange() } }
    /** Type d'équipement à poser, MOVE (déplacer) ou DELETE (retirer) ; null = gestes normaux de la vue. */
    var tool: String? = null
    /** Équipement surligné (numéro dans la liste), -1 si aucun. */
    var selected = -1
        private set
    private var dragging = -1
    private var list = ArrayList<Pool.Equip>()

    companion object {
        const val MOVE = "deplacer"
        const val DELETE = "supprimer"
    }

    fun clearSelection() { selected = -1 }

    /** Équipement le plus proche du rayon (à moins de 25 cm), ou -1. */
    private fun nearest(z: Zone, o: FloatArray, d: FloatArray): Int {
        var best = -1
        var bestD = 0.25f
        for ((i, e) in list.withIndex()) {
            val w = Pool.equipWorld(z, e)
            if (Pool.equipType(e.type).floor) w[1] = Pool.topY(z) - Pool.floorDepth(z, e.x)
            val vx = w[0] - o[0]; val vy = w[1] - o[1]; val vz = w[2] - o[2]
            val t = vx * d[0] + vy * d[1] + vz * d[2]
            if (t <= 0f) continue
            val px = vx - d[0] * t; val py = vy - d[1] * t; val pz = vz - d[2] * t
            val dist = sqrt(px * px + py * py + pz * pz)
            if (dist < bestD) { bestD = dist; best = i }
        }
        return best
    }

    private fun commit(z: Zone) = Pool.setEquipment(z, list)

    /** Doigt posé : vrai si le geste concerne la piscine (la vue ne tourne pas). */
    fun down(x: Float, y: Float): Boolean {
        val t = tool ?: return false
        val z = zone() ?: return false
        list = Pool.equipment(z)
        touched = false
        val (o, d) = ray(x, y)
        val near = nearest(z, o, d)
        if (near >= 0) {
            if (t == DELETE) {
                touch()
                list.removeAt(near)
                selected = -1
                commit(z)
                onChange(true)
                return true
            }
            dragging = near
            selected = near
            onChange(false)
            return true
        }
        if (t == MOVE || t == DELETE) return false
        val hit = Pool.pick(z, o, d) ?: return false
        val type = Pool.equipType(t)
        val e = Pool.Equip(t, hit.x, hit.y, if (type.floor) hit.depth else if (hit.floor) type.depth else hit.depth)
        Pool.clampEquip(z, e)
        touch()
        list.add(e)
        selected = list.size - 1
        dragging = selected
        commit(z)
        onChange(false)
        return true
    }

    fun move(x: Float, y: Float): Boolean {
        if (dragging < 0) return false
        val z = zone() ?: return false
        val e = list.getOrNull(dragging) ?: return false
        val (o, d) = ray(x, y)
        val hit = Pool.pick(z, o, d) ?: return true
        touch()
        e.x = hit.x
        e.y = hit.y
        if (!Pool.equipType(e.type).floor && !hit.floor) e.depth = hit.depth
        Pool.clampEquip(z, e)
        commit(z)
        onChange(false)
        return true
    }

    fun up(): Boolean {
        if (dragging < 0) return false
        dragging = -1
        zone()?.let { commit(it) }
        onChange(true)
        return true
    }
}
