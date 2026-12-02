package com.ambroise.plan3d.inspi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.ambroise.plan3d.model.ColorTools
import com.ambroise.plan3d.model.DetectedItem
import com.ambroise.plan3d.model.Inspiration
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.Locale

/**
 * Analyse hors ligne d'une image d'inspiration :
 * couleurs dominantes, objets reconnus (ML Kit, modèle inclus dans l'appli), matières et mots-clés.
 * À appeler hors du fil principal.
 */
object InspirationAnalyzer {
    private const val TAG = "Plan3D-Inspi"

    private val labeler: ImageLabeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build())
    }
    private val detector: ObjectDetector by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
    }

    /** Mots reconnus (anglais) → meuble du catalogue. */
    private val toType = linkedMapOf(
        "couch" to "canape", "sofa" to "canape", "loveseat" to "canape", "studio couch" to "canape",
        "armchair" to "fauteuil", "chair" to "chaise", "stool" to "chaise",
        "coffee table" to "table_basse", "desk" to "bureau", "table" to "table",
        "bed" to "lit", "bunk bed" to "lit_simple",
        "bookcase" to "bibliotheque", "shelf" to "bibliotheque", "shelving" to "bibliotheque",
        "wardrobe" to "armoire", "cupboard" to "armoire", "closet" to "armoire",
        "drawer" to "commode", "cabinetry" to "commode", "dresser" to "commode", "nightstand" to "chevet",
        "lamp" to "lampadaire", "lampshade" to "lampadaire", "light fixture" to "lampadaire",
        "houseplant" to "plante", "plant" to "plante", "flowerpot" to "plante",
        "rug" to "tapis", "carpet" to "tapis", "mat" to "tapis",
        "television" to "tv", "refrigerator" to "frigo", "countertop" to "cuisine", "kitchen" to "cuisine",
        "infant bed" to "lit_bebe", "crib" to "lit_bebe", "bathtub" to "baignoire", "toilet" to "wc", "sink" to "lavabo",
        "shower" to "douche_italienne", "oven" to "four_colonne", "microwave" to "micro_ondes", "washing machine" to "lave_linge",
        "dishwasher" to "lave_vaisselle", "stairs" to "escalier_droit", "staircase" to "escalier_droit", "bench" to "banc",
        "ottoman" to "pouf", "sideboard" to "buffet", "chandelier" to "suspension", "pendant" to "suspension",
        "coat rack" to "porte_manteau", "vanity" to "coiffeuse", "mirror" to "miroir_mural", "patio" to "salon_jardin",
        "umbrella" to "parasol", "barbecue" to "barbecue", "grill" to "barbecue", "hot tub" to "spa", "jacuzzi" to "spa",
        "tree" to "arbre", "shrub" to "arbuste", "hedge" to "haie_bloc", "pergola" to "pergola", "gazebo" to "pergola",
        "trampoline" to "trampoline", "fireplace" to "cheminee", "stove" to "poele", "cactus" to "cactus"
    )

    /** Matières et accessoires (anglais → français). */
    private val toTag = mapOf(
        "wood" to "bois", "hardwood" to "bois", "plywood" to "bois", "metal" to "métal", "leather" to "cuir",
        "marble" to "marbre", "glass" to "verre", "wicker" to "rotin", "concrete" to "béton", "brick" to "brique",
        "textile" to "tissu", "velvet" to "velours", "linens" to "lin", "wool" to "laine", "ceramic" to "céramique",
        "curtain" to "rideaux", "cushion" to "coussins", "pillow" to "coussins", "mirror" to "miroir", "vase" to "vases",
        "picture frame" to "cadres", "painting" to "tableaux", "art" to "art mural", "chandelier" to "lustre",
        "fireplace" to "cheminée", "tile" to "carrelage", "flooring" to "parquet", "candle" to "bougies",
        "basket" to "paniers", "blanket" to "plaids", "flower" to "fleurs"
    )

    fun analyze(ctx: Context, insp: Inspiration): Boolean {
        val bmp = InspirationImporter.loadBitmap(ctx, insp, 900) ?: return false
        try {
            // 1. Couleurs dominantes
            val (cols, ws) = paletteOf(bmp, Rect(0, 0, bmp.width, bmp.height), 7)
            // 2. Étiquettes de l'image entière
            val image = InputImage.fromBitmap(bmp, 0)
            val labels: List<ImageLabel> = try { Tasks.await(labeler.process(image)) } catch (e: Exception) { Log.w(TAG, "étiquettes", e); emptyList() }
            val tags = LinkedHashSet<String>()
            val items = LinkedHashMap<String, DetectedItem>()
            for (l in labels) {
                val t = l.text.lowercase(Locale.ROOT)
                toTag[t]?.let { tags.add(it) }
                if (toTag[t] == null && toType[t] == null) tags.add(l.text)
            }
            // 3. Objets localisés : on recadre chacun pour le nommer et prendre sa couleur
            val objects = try { Tasks.await(detector.process(image)) } catch (e: Exception) { Log.w(TAG, "objets", e); emptyList() }
            for (o in objects) {
                val box = Rect(o.boundingBox)
                if (!box.intersect(0, 0, bmp.width, bmp.height) || box.width() < 24 || box.height() < 24) continue
                val crop = Bitmap.createBitmap(bmp, box.left, box.top, box.width(), box.height())
                val cropLabels = try { Tasks.await(labeler.process(InputImage.fromBitmap(crop, 0))) } catch (e: Exception) { emptyList() }
                var best: Pair<String, Float>? = null
                for (l in cropLabels) {
                    val type = typeFor(l.text) ?: continue
                    if (best == null || l.confidence > best.second) best = Pair(type, l.confidence)
                }
                for (l in o.labels) {
                    val type = typeFor(l.text) ?: continue
                    if (best == null || l.confidence > best.second) best = Pair(type, l.confidence)
                }
                val b = best ?: continue
                val inner = Rect(box.width() / 5, box.height() / 5, box.width() * 4 / 5, box.height() * 4 / 5)
                val cc = paletteOf(crop, inner, 3).first
                val color = cc.firstOrNull() ?: cols.firstOrNull() ?: 0
                val prev = items[b.first]
                if (prev == null || prev.confidence < b.second) {
                    items[b.first] = DetectedItem(b.first, labelOf(b.first), color, b.second)
                }
            }
            // 4. Meubles cités par les étiquettes mais non localisés
            val accents = ColorTools.accents(cols)
            var k = 0
            for (l in labels) {
                val type = typeFor(l.text) ?: continue
                if (items.containsKey(type)) continue
                val color = accents.getOrNull(k++ % maxOf(1, accents.size)) ?: cols.firstOrNull() ?: 0
                items[type] = DetectedItem(type, labelOf(type), color, l.confidence * 0.8f)
            }
            insp.palette = cols
            insp.weights = ws
            insp.tags = tags.toList()
            insp.items = items.values.sortedByDescending { it.confidence }
            // 5. Style et type de pièce : modèle entraîné sur des photos d'intérieur
            StyleNet.classify(ctx, bmp)?.let { insp.ai = it }
            insp.analyzed = true
            return true
        } catch (e: Exception) {
            Log.e(TAG, "analyse", e)
            return false
        }
    }

    fun typeFor(label: String): String? {
        val t = label.lowercase(Locale.ROOT)
        toType[t]?.let { return it }
        for ((k, v) in toType) if (t.contains(k)) return v
        return null
    }

    private fun labelOf(type: String): String = com.ambroise.plan3d.model.FurnitureCatalog.byId(type).label

    /** Palette d'une zone de l'image (sous-échantillonnée à ~70 px de côté). */
    fun paletteOf(bmp: Bitmap, r: Rect, k: Int): Pair<IntArray, FloatArray> {
        val w = r.width().coerceAtLeast(1)
        val h = r.height().coerceAtLeast(1)
        val step = maxOf(1, maxOf(w, h) / 70)
        val px = ArrayList<Int>()
        var y = r.top
        while (y < r.bottom) {
            var x = r.left
            while (x < r.right) {
                px.add(bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1)) or (0xFF shl 24))
                x += step
            }
            y += step
        }
        return ColorTools.palette(px.toIntArray(), k)
    }
}
