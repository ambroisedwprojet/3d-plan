package com.ambroise.plan3d.model

import kotlin.math.atan2

/** Détecte automatiquement les pièces fermées formées par les murs (faces du graphe planaire). */
object RoomDetector {

    class Face(val points: List<Vec2>, val area: Float, val key: String) {
        val centroid: Vec2 by lazy { Geo.centroid(points) }
        val perimeter: Float by lazy { Geo.perimeter(points) }
    }

    private class HalfEdge(val from: Int, val to: Int, val wallId: Long)

    fun detect(walls: List<Wall>): List<Face> {
        val nodes = ArrayList<Vec2>()
        fun nodeId(p: Vec2): Int {
            for (i in nodes.indices) if (nodes[i].dist(p) < 0.03f) return i
            nodes.add(p)
            return nodes.size - 1
        }

        val hes = ArrayList<HalfEdge>()
        val out = HashMap<Int, MutableList<Int>>()
        for (w in walls) {
            val a = nodeId(w.a)
            val b = nodeId(w.b)
            if (a == b) continue
            hes.add(HalfEdge(a, b, w.id))
            out.getOrPut(a) { ArrayList() }.add(hes.size - 1)
            hes.add(HalfEdge(b, a, w.id))
            out.getOrPut(b) { ArrayList() }.add(hes.size - 1)
        }

        fun angle(h: HalfEdge): Float {
            val p = nodes[h.from]
            val q = nodes[h.to]
            return atan2(q.y - p.y, q.x - p.x)
        }
        for (list in out.values) list.sortBy { angle(hes[it]) }

        val visited = BooleanArray(hes.size)
        val faces = ArrayList<Face>()
        for (start in hes.indices) {
            if (visited[start]) continue
            val loop = ArrayList<Int>()
            var e = start
            var guard = 0
            while (!visited[e] && guard < 10000) {
                visited[e] = true
                loop.add(e)
                val h = hes[e]
                val list = out[h.to] ?: break
                val twin = e xor 1
                val pos = list.indexOf(twin)
                if (pos < 0) break
                e = list[(pos - 1 + list.size) % list.size]
                guard++
            }
            if (e != start || loop.size < 3) continue
            val pts = loop.map { nodes[hes[it].from] }
            val area = Geo.polygonArea(pts)
            if (area > 0.2f) {
                val key = loop.map { hes[it].wallId }.distinct().sorted().joinToString(",")
                faces.add(Face(pts, area, key))
            }
        }
        return faces
    }
}
