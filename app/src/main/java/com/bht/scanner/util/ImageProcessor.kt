package com.bht.scanner.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.bht.scanner.data.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object ImageProcessor {

    data class DetectionResult(
        val corners: List<PointF>,     // Normalized [TL, TR, BR, BL]
        val deskewAngleDeg: Float = 0f,
        val detected: Boolean = false,
        val sourceLabel: String = "Tự động"
    )

    internal data class NormPt(val x: Float, val y: Float)

    internal data class InternalDetection(
        val corners: List<NormPt>,
        val detected: Boolean,
        val sourceLabel: String
    )

    private data class Line2D(val a: Float, val b: Float, val c: Float)

    /**
     * Multi-cue document boundary detector:
     * 1) Smooth RGB + luminance to suppress text & surface grain.
     * 2) Segment foreground document via color/luminance distance from outer border + Otsu + closing
     *    and isolate the single largest center-anchored connected component (removes desk clutter).
     * 3) Snap edge samples along outward/inward normals to directional Sobel gradient peaks and
     *    fit 4 straight lines via 2D RANSAC + orthogonal regression, then intersect lines.
     * 4) Fallback to directional Sobel edge RANSAC for white-on-white / full-frame documents.
     */
    fun detectDocumentCorners(
        source: Bitmap,
        targetMax: Int = 384,
        computeDeskew: Boolean = true
    ): DetectionResult {
        val defaultCorners = defaultQuad()
        return runCatching {
            val scale = min(targetMax.toFloat() / source.width, targetMax.toFloat() / source.height)
                .coerceAtMost(1f)
            val w = (source.width * scale).roundToInt().coerceAtLeast(48)
            val h = (source.height * scale).roundToInt().coerceAtLeast(48)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source

            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            if (small !== source) small.recycle()

            val det = detectQuadFromArgbPixels(pixels, w, h)
            val angle = if (computeDeskew) estimateDeskewAngle(source) else 0f
            DetectionResult(
                corners = det.corners.map { PointF(it.x, it.y) },
                deskewAngleDeg = angle,
                detected = det.detected,
                sourceLabel = det.sourceLabel
            )
        }.getOrDefault(DetectionResult(defaultCorners, 0f, false, "Khung mặc định"))
    }

    internal fun defaultQuad(): List<PointF> = listOf(
        PointF(0.03f, 0.03f),
        PointF(0.97f, 0.03f),
        PointF(0.97f, 0.97f),
        PointF(0.03f, 0.97f)
    )

    internal fun defaultNormQuad(): List<NormPt> = listOf(
        NormPt(0.03f, 0.03f),
        NormPt(0.97f, 0.03f),
        NormPt(0.97f, 0.97f),
        NormPt(0.03f, 0.97f)
    )

    internal fun detectQuadFromArgbPixels(pixels: IntArray, w: Int, h: Int): InternalDetection {
        val defaultCorners = defaultNormQuad()
        val n = w * h
        if (pixels.size < n || w < 32 || h < 32) {
            return InternalDetection(defaultCorners, false, "Khung mặc định")
        }

        val rRaw = IntArray(n)
        val gRaw = IntArray(n)
        val bRaw = IntArray(n)
        val lRaw = IntArray(n)
        for (i in 0 until n) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            rRaw[i] = r
            gRaw[i] = g
            bRaw[i] = b
            lRaw[i] = (r * 299 + g * 587 + b * 114) / 1000
        }

        // 5x5 separable box blur to wipe out text & texture while keeping document borders crisp
        val rSm = boxBlur5(rRaw, w, h)
        val gSm = boxBlur5(gRaw, w, h)
        val bSm = boxBlur5(bRaw, w, h)
        val lSm = boxBlur5(lRaw, w, h)

        // Sobel gradient on smoothed luminance
        val gx = FloatArray(n)
        val gy = FloatArray(n)
        val gMag = FloatArray(n)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val dx = (-lSm[idx - w - 1] + lSm[idx - w + 1]
                        - 2 * lSm[idx - 1] + 2 * lSm[idx + 1]
                        - lSm[idx + w - 1] + lSm[idx + w + 1]).toFloat()
                val dy = (-lSm[idx - w - 1] - 2 * lSm[idx - w] - lSm[idx - w + 1]
                        + lSm[idx + w - 1] + 2 * lSm[idx + w] + lSm[idx + w + 1]).toFloat()
                gx[idx] = dx
                gy[idx] = dy
                gMag[idx] = hypot(dx, dy)
            }
        }

        val candidates = ArrayList<Pair<List<NormPt>, String>>(6)

        fun tryMaskCandidate(maskRaw: BooleanArray, label: String, alreadyCenterOnly: Boolean = false) {
            val holed = fillInteriorHoles(maskRaw, w, h)
            val closed = morphClose5x5(holed, w, h)
            val blob = if (alreadyCenterOnly) closed else (extractMainCenterComponent(closed, w, h) ?: return)
            val roughCorners = findQuadFromBlobConvexHull(blob, w, h) ?: findRoughCornersOnMask(blob, w, h) ?: return
            val orderedRough = orderQuadClockwise(roughCorners)
            val refined = refineQuadWithSobelAndRansac(orderedRough, gx, gy, gMag, lSm, w, h)
            if (isValidQuad(refined)) {
                candidates.add(refined to label)
            } else {
                val normRough = orderedRough.map {
                    NormPt((it.x / w).coerceIn(0f, 1f), (it.y / h).coerceIn(0f, 1f))
                }
                if (isValidQuad(normRough)) {
                    candidates.add(normRough to label)
                }
            }
        }

        // Stage A0: Center-Seeded Region Growing with Edge-Barrier (most accurate on real messy desks!)
        val centerSamplesR = ArrayList<Int>(256)
        val centerSamplesG = ArrayList<Int>(256)
        val centerSamplesB = ArrayList<Int>(256)
        val centerSamplesL = ArrayList<Int>(256)
        val cX0 = (w * 0.34f).toInt()
        val cX1 = (w * 0.66f).toInt()
        val cY0 = (h * 0.34f).toInt()
        val cY1 = (h * 0.66f).toInt()
        val centerIdxList = ArrayList<Int>(1024)
        for (y in cY0 until cY1 step 2) {
            for (x in cX0 until cX1 step 2) {
                centerIdxList.add(y * w + x)
            }
        }
        // Take upper-brightest 75% pixels inside center box to estimate true paper tone (ignoring dark text ink)
        val sortedCenterByL = centerIdxList.sortedBy { lSm[it] }
        val paperSubset = if (sortedCenterByL.size > 16) {
            sortedCenterByL.subList((sortedCenterByL.size * 0.45f).toInt(), (sortedCenterByL.size * 0.92f).toInt())
        } else sortedCenterByL
        for (idx in paperSubset) {
            centerSamplesR.add(rSm[idx])
            centerSamplesG.add(gSm[idx])
            centerSamplesB.add(bSm[idx])
            centerSamplesL.add(lSm[idx])
        }
        val seedR = if (centerSamplesR.isNotEmpty()) centerSamplesR.sorted()[centerSamplesR.size / 2] else 220
        val seedG = if (centerSamplesG.isNotEmpty()) centerSamplesG.sorted()[centerSamplesG.size / 2] else 220
        val seedB = if (centerSamplesB.isNotEmpty()) centerSamplesB.sorted()[centerSamplesB.size / 2] else 220
        val seedL = if (centerSamplesL.isNotEmpty()) centerSamplesL.sorted()[centerSamplesL.size / 2] else 220

        val seedDiff = IntArray(n)
        for (i in 0 until n) {
            val dl = abs(lSm[i] - seedL)
            val dc = (abs(rSm[i] - seedR) + abs(gSm[i] - seedG) + abs(bSm[i] - seedB)) / 3
            seedDiff[i] = (dl + (dc * 8) / 10).coerceIn(0, 255)
        }

        // Try 3 adaptive tolerances with gradient edge-wall guard so white paper on light desk won't leak
        for (tol in intArrayOf(28, 44, 62)) {
            val grown = growCenterPaperRegion(seedDiff, gMag, w, h, tol = tol, edgeBarrier = 36f)
            if (grown != null) {
                tryMaskCandidate(grown, "Tự nhận diện trang giấy", alreadyCenterOnly = true)
            }
        }

        // Stage A1: Paper Whiteness / Neutrality segmentation (immune to colored wood desks & edge touching)
        val whiteness = IntArray(n)
        for (i in 0 until n) {
            val r = rSm[i]
            val g = gSm[i]
            val b = bSm[i]
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            whiteness[i] = (lSm[i] - ((maxC - minC) * 65) / 100).coerceIn(0, 255)
        }
        val otsuWhite = computeOtsuThreshold(whiteness)
        var whiteCnt = 0
        for (v in whiteness) if (v >= otsuWhite) whiteCnt++
        val whiteRatio = whiteCnt.toFloat() / n.toFloat()
        if (whiteRatio in 0.12f..0.90f) {
            tryMaskCandidate(BooleanArray(n) { whiteness[it] >= otsuWhite }, "Tự nhận diện trang giấy")
        }

        // Stage A2: Corner-sampled border color distance (handles colored ID cards / covers on light tables)
        val cornerPts = ArrayList<Int>(w * 2)
        val cw = max(3, (w * 0.06f).toInt())
        val ch = max(3, (h * 0.06f).toInt())
        for (y in 0 until h) {
            if (y < ch || y >= h - ch) {
                for (x in 0 until cw) cornerPts.add(y * w + x)
                for (x in (w - cw) until w) cornerPts.add(y * w + x)
            }
        }
        val borderR = medianOfChannel(rSm, cornerPts)
        val borderG = medianOfChannel(gSm, cornerPts)
        val borderB = medianOfChannel(bSm, cornerPts)
        val borderL = medianOfChannel(lSm, cornerPts)

        val distMap = IntArray(n)
        for (i in 0 until n) {
            val dl = abs(lSm[i] - borderL)
            val dr = abs(rSm[i] - borderR)
            val dg = abs(gSm[i] - borderG)
            val db = abs(bSm[i] - borderB)
            distMap[i] = (dl + (dr + dg + db) / 3).coerceIn(0, 255)
        }
        val otsuDist = computeOtsuThreshold(distMap)
        var highDistCount = 0
        for (v in distMap) if (v >= otsuDist) highDistCount++
        val highRatio = highDistCount.toFloat() / n.toFloat()
        if (otsuDist >= 14 && highRatio in 0.12f..0.90f) {
            tryMaskCandidate(BooleanArray(n) { distMap[it] >= otsuDist }, "Tự nhận diện biên & màu")
        }

        // Stage B: Outer-to-inner first-ridge Sobel RANSAC (white-on-white / full-frame / uneven light)
        val rawB = detectQuadFromDirectionalEdges(gx, gy, gMag, lSm, w, h)
        if (rawB != null && isValidQuad(rawB)) {
            candidates.add(orderNormQuadClockwise(rawB) to "Tự nhận diện đường viền")
        }

        val bestPair = candidates.maxByOrNull { (quad, _) ->
            scoreQuadEdgeAlignment(quad, gx, gy, gMag, lSm, rSm, gSm, bSm, seedL, seedR, seedG, seedB, w, h)
        }

        val detected = bestPair != null
        return InternalDetection(
            corners = bestPair?.first ?: defaultCorners,
            detected = detected,
            sourceLabel = bestPair?.second ?: "Khung mặc định"
        )
    }

    private fun growCenterPaperRegion(
        seedDiff: IntArray,
        gMag: FloatArray,
        w: Int,
        h: Int,
        tol: Int,
        edgeBarrier: Float
    ): BooleanArray? {
        val n = w * h
        val visited = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0

        val x0 = (w * 0.38f).toInt()
        val x1 = (w * 0.62f).toInt()
        val y0 = (h * 0.38f).toInt()
        val y1 = (h * 0.62f).toInt()
        for (y in y0 until y1 step 2) {
            for (x in x0 until x1 step 2) {
                val idx = y * w + x
                if (seedDiff[idx] <= min(tol, 24) && !visited[idx]) {
                    visited[idx] = true
                    queue[tail++] = idx
                }
            }
        }
        if (tail == 0) return null

        var area = 0
        var borderHits = 0
        while (head < tail) {
            val idx = queue[head++]
            area++
            val x = idx % w
            val y = idx / w
            if (x <= 1 || x >= w - 2 || y <= 1 || y >= h - 2) borderHits++

            fun tryVisit(ni: Int) {
                if (!visited[ni] && seedDiff[ni] <= tol && gMag[ni] < edgeBarrier) {
                    visited[ni] = true
                    queue[tail++] = ni
                }
            }
            if (x > 0) tryVisit(idx - 1)
            if (x < w - 1) tryVisit(idx + 1)
            if (y > 0) tryVisit(idx - w)
            if (y < h - 1) tryVisit(idx + w)
        }

        val ratio = area.toFloat() / n.toFloat()
        val borderRatio = borderHits.toFloat() / max(1, area).toFloat()
        return if (ratio in 0.12f..0.92f && borderRatio < 0.38f) visited else null
    }

    /**
     * Flood-fills exterior background from image borders on !mask so any dark paragraphs,
     * black banners, tables, or photos enclosed inside the paper are filled cleanly.
     */
    private fun fillInteriorHoles(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val n = w * h
        val exterior = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0

        fun seed(idx: Int) {
            if (!mask[idx] && !exterior[idx]) {
                exterior[idx] = true
                queue[tail++] = idx
            }
        }
        for (x in 0 until w) {
            seed(x)
            seed((h - 1) * w + x)
        }
        for (y in 0 until h) {
            seed(y * w)
            seed(y * w + w - 1)
        }

        while (head < tail) {
            val idx = queue[head++]
            val x = idx % w
            val y = idx / w
            if (x > 0) seed(idx - 1)
            if (x < w - 1) seed(idx + 1)
            if (y > 0) seed(idx - w)
            if (y < h - 1) seed(idx + w)
        }
        return BooleanArray(n) { mask[it] || !exterior[it] }
    }

    private fun boxBlur5(src: IntArray, w: Int, h: Int): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sum = 0
                var cnt = 0
                for (dx in -2..2) {
                    val nx = x + dx
                    if (nx in 0 until w) {
                        sum += src[row + nx]
                        cnt++
                    }
                }
                tmp[row + x] = sum / cnt
            }
        }
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sum = 0
                var cnt = 0
                for (dy in -2..2) {
                    val ny = y + dy
                    if (ny in 0 until h) {
                        sum += tmp[ny * w + x]
                        cnt++
                    }
                }
                out[row + x] = sum / cnt
            }
        }
        return out
    }

    private fun medianOfChannel(ch: IntArray, indices: List<Int>): Int {
        if (indices.isEmpty()) return 128
        val hist = IntArray(256)
        for (idx in indices) hist[ch[idx].coerceIn(0, 255)]++
        val target = indices.size / 2
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) return v
        }
        return 128
    }

    private fun computeOtsuThreshold(values: IntArray): Int {
        val hist = IntArray(256)
        for (v in values) hist[v.coerceIn(0, 255)]++
        val total = values.size.toDouble()
        var sumAll = 0.0
        for (t in 0..255) sumAll += t * hist[t]

        var sumB = 0.0
        var wB = 0.0
        var maxBetween = -1.0
        var bestT = 32

        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > maxBetween) {
                maxBetween = between
                bestT = t
            }
        }
        return bestT
    }

    private fun morphClose5x5(src: BooleanArray, w: Int, h: Int): BooleanArray {
        fun dilate(input: BooleanArray): BooleanArray {
            val out = BooleanArray(w * h)
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    if (input[idx] || input[idx - 1] || input[idx + 1] || input[idx - w] || input[idx + w]) {
                        out[idx] = true
                    }
                }
            }
            return out
        }
        fun erode(input: BooleanArray): BooleanArray {
            val out = BooleanArray(w * h)
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    if (input[idx] && input[idx - 1] && input[idx + 1] && input[idx - w] && input[idx + w]) {
                        out[idx] = true
                    }
                }
            }
            return out
        }
        return erode(erode(dilate(dilate(src))))
    }

    private fun extractMainCenterComponent(mask: BooleanArray, w: Int, h: Int): BooleanArray? {
        val n = w * h
        val labels = IntArray(n)
        val queue = IntArray(n)
        var currentLabel = 0
        var bestLabel = 0
        var bestScore = -1.0

        val cMinX = (w * 0.22f).toInt()
        val cMaxX = (w * 0.78f).toInt()
        val cMinY = (h * 0.22f).toInt()
        val cMaxY = (h * 0.78f).toInt()

        for (start in 0 until n) {
            if (!mask[start] || labels[start] != 0) continue
            currentLabel++
            var head = 0
            var tail = 0
            queue[tail++] = start
            labels[start] = currentLabel

            var area = 0
            var centerHits = 0
            var borderHits = 0

            while (head < tail) {
                val idx = queue[head++]
                area++
                val x = idx % w
                val y = idx / w
                if (x in cMinX..cMaxX && y in cMinY..cMaxY) centerHits++
                if (x <= 2 || x >= w - 3 || y <= 2 || y >= h - 3) borderHits++

                val n1 = idx - 1
                if (x > 0 && mask[n1] && labels[n1] == 0) { labels[n1] = currentLabel; queue[tail++] = n1 }
                val n2 = idx + 1
                if (x < w - 1 && mask[n2] && labels[n2] == 0) { labels[n2] = currentLabel; queue[tail++] = n2 }
                val n3 = idx - w
                if (y > 0 && mask[n3] && labels[n3] == 0) { labels[n3] = currentLabel; queue[tail++] = n3 }
                val n4 = idx + w
                if (y < h - 1 && mask[n4] && labels[n4] == 0) { labels[n4] = currentLabel; queue[tail++] = n4 }
            }

            val areaRatio = area.toFloat() / n.toFloat()
            val borderRatio = borderHits.toFloat() / max(1, area).toFloat()
            // Favor large blobs in center; allow paper touching 1-2 sides of the photo
            if (areaRatio in 0.10f..0.94f && centerHits > 20 && borderRatio < 0.45f) {
                val score = centerHits * 3.0 + area
                if (score > bestScore) {
                    bestScore = score
                    bestLabel = currentLabel
                }
            }
        }

        if (bestLabel == 0) return null
        return BooleanArray(n) { labels[it] == bestLabel }
    }

    private fun findQuadFromBlobConvexHull(mask: BooleanArray, w: Int, h: Int): List<NormPt>? {
        val boundary = ArrayList<NormPt>(512)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                if (!mask[idx]) continue
                if (mask[idx - 1] && mask[idx + 1] && mask[idx - w] && mask[idx + w]) continue
                boundary.add(NormPt(x.toFloat(), y.toFloat()))
            }
        }
        if (boundary.size < 16) return null

        // Andrew's monotone chain convex hull
        val sorted = boundary.sortedWith(compareBy<NormPt> { it.x }.thenBy { it.y })
        val hull = ArrayList<NormPt>(sorted.size / 2)
        fun cross(o: NormPt, a: NormPt, b: NormPt): Float =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

        for (p in sorted) {
            while (hull.size >= 2 && cross(hull[hull.size - 2], hull[hull.size - 1], p) <= 0f) {
                hull.removeAt(hull.size - 1)
            }
            hull.add(p)
        }
        val lowerSize = hull.size + 1
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (hull.size >= lowerSize && cross(hull[hull.size - 2], hull[hull.size - 1], p) <= 0f) {
                hull.removeAt(hull.size - 1)
            }
            hull.add(p)
        }
        if (hull.size > 1) hull.removeAt(hull.size - 1)
        if (hull.size < 4) return null

        // Reduce convex polygon to 4 vertices by iteratively dropping the vertex
        // forming the smallest triangle area with its two neighbors.
        while (hull.size > 4) {
            var minArea = Float.MAX_VALUE
            var minIdx = 0
            val m = hull.size
            for (i in 0 until m) {
                val prev = hull[(i - 1 + m) % m]
                val curr = hull[i]
                val next = hull[(i + 1) % m]
                val triArea = abs(cross(prev, curr, next))
                if (triArea < minArea) {
                    minArea = triArea
                    minIdx = i
                }
            }
            hull.removeAt(minIdx)
        }
        return hull
    }

    private fun orderQuadClockwise(pts: List<NormPt>): List<NormPt> {
        if (pts.size != 4) return pts
        val cx = pts.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = pts.sumOf { it.y.toDouble() }.toFloat() / 4f
        val cw = pts.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        // Rotate list so TL (minimum x+y) comes first
        var tlIdx = 0
        var bestSum = Float.MAX_VALUE
        cw.forEachIndexed { idx, p ->
            if (p.x + p.y < bestSum) {
                bestSum = p.x + p.y
                tlIdx = idx
            }
        }
        return List(4) { cw[(tlIdx + it) % 4] }
    }

    private fun orderNormQuadClockwise(pts: List<NormPt>): List<NormPt> = orderQuadClockwise(pts)

    private fun scoreQuadEdgeAlignment(
        normQuad: List<NormPt>,
        gx: FloatArray,
        gy: FloatArray,
        gMag: FloatArray,
        lSm: IntArray,
        rSm: IntArray,
        gSm: IntArray,
        bSm: IntArray,
        seedL: Int,
        seedR: Int,
        seedG: Int,
        seedB: Int,
        w: Int,
        h: Int
    ): Float {
        var totalRegionScore = 0f
        var totalEdgeScore = 0f
        var exteriorPaperLeak = 0
        var count = 0

        for (side in 0 until 4) {
            val a = NormPt(normQuad[side].x * w, normQuad[side].y * h)
            val b = NormPt(normQuad[(side + 1) % 4].x * w, normQuad[(side + 1) % 4].y * h)
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len < 8f) continue
            // Clockwise edge: outward normal is (+ty, -tx)
            val tx = (b.x - a.x) / len
            val ty = (b.y - a.y) / len
            val nx = ty
            val ny = -tx

            for (s in 2..18) {
                val t = s / 20f
                val sx = (a.x + (b.x - a.x) * t).roundToInt()
                val sy = (a.y + (b.y - a.y) * t).roundToInt()

                // Wide outside vs inside samples (6px, 10px) so thin inner table lines have ~0 contrast!
                var outL = 0f; var outR = 0f; var outG = 0f; var outB = 0f; var outCnt = 0
                var inL = 0f; var inR = 0f; var inG = 0f; var inB = 0f; var inCnt = 0
                for (dist in intArrayOf(6, 10)) {
                    val ox = (sx + nx * dist).roundToInt()
                    val oy = (sy + ny * dist).roundToInt()
                    if (ox in 0 until w && oy in 0 until h) {
                        val oi = oy * w + ox
                        outL += lSm[oi]; outR += rSm[oi]; outG += gSm[oi]; outB += bSm[oi]
                        outCnt++
                    }
                    val ix = (sx - nx * dist).roundToInt()
                    val iy = (sy - ny * dist).roundToInt()
                    if (ix in 0 until w && iy in 0 until h) {
                        val ii = iy * w + ix
                        inL += lSm[ii]; inR += rSm[ii]; inG += gSm[ii]; inB += bSm[ii]
                        inCnt++
                    }
                }

                var regionContrast = 0f
                if (outCnt > 0 && inCnt > 0) {
                    outL /= outCnt; outR /= outCnt; outG /= outCnt; outB /= outCnt
                    inL /= inCnt; inR /= inCnt; inG /= inCnt; inB /= inCnt
                    val dl = abs(inL - outL)
                    val dc = (abs(inR - outR) + abs(inG - outG) + abs(inB - outB)) / 3f
                    regionContrast = dl + dc * 0.7f

                    // Penalize candidate boxes whose exterior is STILL the exact same paper color as seed!
                    val outSeedDiff = abs(outL - seedL) + (abs(outR - seedR) + abs(outG - seedG) + abs(outB - seedB)) / 3f
                    if (outSeedDiff < 18f) exteriorPaperLeak++
                }

                var bestEdge = 0f
                for (d in -3..3) {
                    val px = (sx + nx * d).roundToInt()
                    val py = (sy + ny * d).roundToInt()
                    if (px in 2 until w - 2 && py in 2 until h - 2) {
                        val idx = py * w + px
                        val align = abs(gx[idx] * nx + gy[idx] * ny)
                        if (align > bestEdge && gMag[idx] > 14f) bestEdge = align
                    }
                }

                totalRegionScore += regionContrast
                totalEdgeScore += bestEdge.coerceAtMost(140f) // Cap huge dark table line spikes
                count++
            }
        }
        if (count == 0) return 0f
        val avgRegion = totalRegionScore / count
        val avgEdge = totalEdgeScore / count
        val leakRatio = exteriorPaperLeak.toFloat() / count.toFloat()
        val areaBonus = 1f + 0.35f * polygonArea(normQuad)
        val leakPenalty = (1f - leakRatio * 0.75f).coerceAtLeast(0.15f)
        return (avgRegion * 2.2f + avgEdge * 0.45f) * areaBonus * leakPenalty
    }

    private fun findRoughCornersOnMask(mask: BooleanArray, w: Int, h: Int): List<NormPt>? {
        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE
        var maxDiff = Int.MIN_VALUE

        var tlX = 0; var tlY = 0
        var trX = 0; var trY = 0
        var brX = 0; var brY = 0
        var blX = 0; var blY = 0
        var found = false

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                if (!mask[idx]) continue
                // Require boundary pixel on the clean blob
                if (mask[idx - 1] && mask[idx + 1] && mask[idx - w] && mask[idx + w]) continue
                found = true
                val sum = x + y
                val diff = x - y
                if (sum < minSum) { minSum = sum; tlX = x; tlY = y }
                if (sum > maxSum) { maxSum = sum; brX = x; brY = y }
                if (diff > maxDiff) { maxDiff = diff; trX = x; trY = y }
                if (diff < minDiff) { minDiff = diff; blX = x; blY = y }
            }
        }
        if (!found) return null
        return listOf(
            NormPt(tlX.toFloat(), tlY.toFloat()),
            NormPt(trX.toFloat(), trY.toFloat()),
            NormPt(brX.toFloat(), brY.toFloat()),
            NormPt(blX.toFloat(), blY.toFloat())
        )
    }

    private fun refineQuadWithSobelAndRansac(
        roughPx: List<NormPt>,
        gx: FloatArray,
        gy: FloatArray,
        gMag: FloatArray,
        lSm: IntArray,
        w: Int,
        h: Int
    ): List<NormPt> {
        val searchRadius = max(5, (min(w, h) * 0.025f).toInt())
        val lines = ArrayList<Line2D>(4)

        for (side in 0 until 4) {
            val a = roughPx[side]
            val b = roughPx[(side + 1) % 4]
            val edgeLen = hypot(b.x - a.x, b.y - a.y)
            if (edgeLen < 16f) return emptyList()

            // Unit tangent A->B and outward normal (clockwise polygon in screen coords)
            val tx = (b.x - a.x) / edgeLen
            val ty = (b.y - a.y) / edgeLen
            val nx = ty
            val ny = -tx

            val snappedPts = ArrayList<NormPt>(24)
            val samples = 24
            for (s in 0 until samples) {
                val t = 0.12f + 0.76f * (s.toFloat() / (samples - 1))
                val sx = a.x + (b.x - a.x) * t
                val sy = a.y + (b.y - a.y) * t

                var bestScore = 18f
                var bestPx = sx
                var bestPy = sy

                for (d in -searchRadius..searchRadius) {
                    val px = (sx + nx * d).roundToInt()
                    val py = (sy + ny * d).roundToInt()
                    if (px !in 4 until w - 4 || py !in 4 until h - 4) continue
                    val idx = py * w + px
                    val dirGrad = abs(gx[idx] * nx + gy[idx] * ny)
                    val ox = (px + nx * 4).roundToInt().coerceIn(0, w - 1)
                    val oy = (py + ny * 4).roundToInt().coerceIn(0, h - 1)
                    val ix = (px - nx * 4).roundToInt().coerceIn(0, w - 1)
                    val iy = (py - ny * 4).roundToInt().coerceIn(0, h - 1)
                    // Favor boundaries separating different inside/outside region luminance
                    val regionDiff = abs(lSm[iy * w + ix] - lSm[oy * w + ox]).toFloat()
                    val score = (dirGrad * 0.7f + regionDiff * 1.1f) * (1f - 0.04f * abs(d))
                    if (score > bestScore && gMag[idx] > 18f) {
                        bestScore = score
                        bestPx = px.toFloat()
                        bestPy = py.toFloat()
                    }
                }
                snappedPts.add(NormPt(bestPx, bestPy))
            }

            val fitted = fitLineRansac(snappedPts, inlierDist = 2.4f) ?: lineFromTwoPoints(a, b) ?: return emptyList()
            lines.add(fitted)
        }

        // Intersect adjacent lines: TL = L3 ∩ L0, TR = L0 ∩ L1, BR = L1 ∩ L2, BL = L2 ∩ L3
        val tl = intersectLines(lines[3], lines[0]) ?: return emptyList()
        val tr = intersectLines(lines[0], lines[1]) ?: return emptyList()
        val br = intersectLines(lines[1], lines[2]) ?: return emptyList()
        val bl = intersectLines(lines[2], lines[3]) ?: return emptyList()

        return listOf(tl, tr, br, bl).map {
            NormPt((it.x / w).coerceIn(0f, 1f), (it.y / h).coerceIn(0f, 1f))
        }
    }

    private fun detectQuadFromDirectionalEdges(
        gx: FloatArray,
        gy: FloatArray,
        gMag: FloatArray,
        lSm: IntArray,
        w: Int,
        h: Int
    ): List<NormPt>? {
        val marginX = max(3, (w * 0.02f).toInt())
        val marginY = max(3, (h * 0.02f).toInt())
        val bandY = (h * 0.36f).toInt()
        val bandX = (w * 0.36f).toInt()
        val minGrad = 22f

        // Scan OUTSIDE-INWARD and stop at the FIRST local ridge separating distinct outer/inner regions!
        // This prevents bold black headings/tables inside the document from hijacking the paper border.
        fun firstRidgeInColumn(x: Int, startY: Int, endY: Int, stepY: Int): Int {
            var y = startY
            while ((stepY > 0 && y < endY - 2) || (stepY < 0 && y > endY + 2)) {
                val idx = y * w + x
                val score = abs(gy[idx]) - 0.5f * abs(gx[idx])
                if (score > minGrad && gMag[idx] > minGrad) {
                    val prevScore = abs(gy[(y - stepY) * w + x]) - 0.5f * abs(gx[(y - stepY) * w + x])
                    val nextScore = abs(gy[(y + stepY) * w + x]) - 0.5f * abs(gx[(y + stepY) * w + x])
                    if (score >= prevScore && score >= nextScore) {
                        val yOut = (y - stepY * 4).coerceIn(0, h - 1)
                        val yIn = (y + stepY * 4).coerceIn(0, h - 1)
                        val diff = abs(lSm[yIn * w + x] - lSm[yOut * w + x])
                        if (diff >= 10 || score > 34f) return y
                    }
                }
                y += stepY
            }
            return -1
        }

        fun firstRidgeInRow(y: Int, startX: Int, endX: Int, stepX: Int): Int {
            var x = startX
            while ((stepX > 0 && x < endX - 2) || (stepX < 0 && x > endX + 2)) {
                val idx = y * w + x
                val score = abs(gx[idx]) - 0.5f * abs(gy[idx])
                if (score > minGrad && gMag[idx] > minGrad) {
                    val prevScore = abs(gx[y * w + x - stepX]) - 0.5f * abs(gy[y * w + x - stepX])
                    val nextScore = abs(gx[y * w + x + stepX]) - 0.5f * abs(gy[y * w + x + stepX])
                    if (score >= prevScore && score >= nextScore) {
                        val xOut = (x - stepX * 4).coerceIn(0, w - 1)
                        val xIn = (x + stepX * 4).coerceIn(0, w - 1)
                        val diff = abs(lSm[y * w + xIn] - lSm[y * w + xOut])
                        if (diff >= 10 || score > 34f) return x
                    }
                }
                x += stepX
            }
            return -1
        }

        val topPts = ArrayList<NormPt>()
        val botPts = ArrayList<NormPt>()
        for (x in (w * 0.14f).toInt() until (w * 0.86f).toInt() step 2) {
            val ty = firstRidgeInColumn(x, marginY, bandY, 1)
            if (ty > 0) topPts.add(NormPt(x.toFloat(), ty.toFloat()))
            val by = firstRidgeInColumn(x, h - marginY, h - bandY, -1)
            if (by > 0) botPts.add(NormPt(x.toFloat(), by.toFloat()))
        }

        val leftPts = ArrayList<NormPt>()
        val rightPts = ArrayList<NormPt>()
        for (y in (h * 0.14f).toInt() until (h * 0.86f).toInt() step 2) {
            val lx = firstRidgeInRow(y, marginX, bandX, 1)
            if (lx > 0) leftPts.add(NormPt(lx.toFloat(), y.toFloat()))
            val rx = firstRidgeInRow(y, w - marginX, w - bandX, -1)
            if (rx > 0) rightPts.add(NormPt(rx.toFloat(), y.toFloat()))
        }

        val minSupportX = max(10, (w * 0.14f).toInt())
        val minSupportY = max(10, (h * 0.14f).toInt())

        val topLine = fitLineRansacWithMinInliers(topPts, 3.0f, minSupportX)
        val botLine = fitLineRansacWithMinInliers(botPts, 3.0f, minSupportX)
        val leftLine = fitLineRansacWithMinInliers(leftPts, 3.0f, minSupportY)
        val rightLine = fitLineRansacWithMinInliers(rightPts, 3.0f, minSupportY)

        // Require at least 2 strong fitted boundaries to consider this a real detection
        val foundSides = listOfNotNull(topLine, botLine, leftLine, rightLine).size
        if (foundSides < 2) return null

        val lTop = topLine ?: lineFromTwoPoints(NormPt(0f, marginY.toFloat()), NormPt(w.toFloat(), marginY.toFloat()))!!
        val lBot = botLine ?: lineFromTwoPoints(NormPt(0f, (h - marginY).toFloat()), NormPt(w.toFloat(), (h - marginY).toFloat()))!!
        val lLeft = leftLine ?: lineFromTwoPoints(NormPt(marginX.toFloat(), 0f), NormPt(marginX.toFloat(), h.toFloat()))!!
        val lRight = rightLine ?: lineFromTwoPoints(NormPt((w - marginX).toFloat(), 0f), NormPt((w - marginX).toFloat(), h.toFloat()))!!

        val tl = intersectLines(lLeft, lTop) ?: return null
        val tr = intersectLines(lTop, lRight) ?: return null
        val br = intersectLines(lRight, lBot) ?: return null
        val bl = intersectLines(lBot, lLeft) ?: return null

        return listOf(tl, tr, br, bl).map {
            NormPt((it.x / w).coerceIn(0f, 1f), (it.y / h).coerceIn(0f, 1f))
        }
    }

    private fun lineFromTwoPoints(p1: NormPt, p2: NormPt): Line2D? {
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) return null
        val a = -dy / len
        val b = dx / len
        val c = -(a * p1.x + b * p1.y)
        return Line2D(a, b, c)
    }

    private fun fitLineRansac(pts: List<NormPt>, inlierDist: Float): Line2D? =
        fitLineRansacWithMinInliers(pts, inlierDist, max(4, pts.size / 3))

    private fun fitLineRansacWithMinInliers(pts: List<NormPt>, inlierDist: Float, minInliers: Int): Line2D? {
        if (pts.size < max(4, minInliers)) return null
        var bestLine: Line2D? = null
        var bestCount = 0

        // Deterministic stride sampling for predictable fast RANSAC
        val n = pts.size
        val step1 = max(1, n / 12)
        val step2 = max(1, n / 10)
        var i = 0
        while (i < n) {
            var j = i + step2
            while (j < n) {
                val cand = lineFromTwoPoints(pts[i], pts[j])
                if (cand != null) {
                    var count = 0
                    for (p in pts) {
                        val d = abs(cand.a * p.x + cand.b * p.y + cand.c)
                        if (d <= inlierDist) count++
                    }
                    if (count > bestCount) {
                        bestCount = count
                        bestLine = cand
                    }
                }
                j += step2
            }
            i += step1
        }

        val initial = bestLine ?: return null
        if (bestCount < minInliers) return null

        // Orthogonal regression refit on all inliers
        val inliers = pts.filter { abs(initial.a * it.x + initial.b * it.y + initial.c) <= inlierDist }
        if (inliers.size < 2) return initial

        var mx = 0f
        var my = 0f
        for (p in inliers) { mx += p.x; my += p.y }
        mx /= inliers.size
        my /= inliers.size

        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (p in inliers) {
            val dx = (p.x - mx).toDouble()
            val dy = (p.y - my).toDouble()
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        val phi = 0.5 * atan2(2.0 * sxy, sxx - syy)
        val a = (-sin(phi)).toFloat()
        val b = cos(phi).toFloat()
        val c = -(a * mx + b * my)
        return Line2D(a, b, c)
    }

    private fun intersectLines(l1: Line2D, l2: Line2D): NormPt? {
        val det = l1.a * l2.b - l2.a * l1.b
        if (abs(det) < 1e-4f) return null
        val x = (l1.b * l2.c - l2.b * l1.c) / det
        val y = (l1.c * l2.a - l2.c * l1.a) / det
        return NormPt(x, y)
    }

    private fun isValidQuad(pts: List<NormPt>): Boolean {
        if (pts.size != 4) return false
        for (p in pts) {
            if (p.x.isNaN() || p.y.isNaN() || p.x < -0.05f || p.x > 1.05f || p.y < -0.05f || p.y > 1.05f) {
                return false
            }
        }
        val area = polygonArea(pts)
        if (area < 0.12f || area > 0.96f) return false

        // Check convexity & consistent clockwise winding (cross products all positive in screen coords)
        var signs = 0
        for (i in 0 until 4) {
            val p0 = pts[i]
            val p1 = pts[(i + 1) % 4]
            val p2 = pts[(i + 2) % 4]
            val cross = (p1.x - p0.x) * (p2.y - p1.y) - (p1.y - p0.y) * (p2.x - p1.x)
            if (cross > 0.001f) signs++ else if (cross < -0.001f) signs--
        }
        if (abs(signs) != 4) return false

        // Check minimum edge lengths (>= 18% of frame) and reasonable interior angles (45°..135°)
        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val ux = prev.x - curr.x
            val uy = prev.y - curr.y
            val vx = next.x - curr.x
            val vy = next.y - curr.y
            val lenU = hypot(ux, uy)
            val lenV = hypot(vx, vy)
            if (lenV < 0.18f || lenU < 0.18f) return false
            val cosAngle = (ux * vx + uy * vy) / (lenU * lenV)
            if (abs(cosAngle) > 0.72f) return false
        }
        val d1 = hypot(pts[2].x - pts[0].x, pts[2].y - pts[0].y)
        val d2 = hypot(pts[3].x - pts[1].x, pts[3].y - pts[1].y)
        if (min(d1, d2) / max(d1, d2).coerceAtLeast(1e-3f) < 0.50f) return false
        return true
    }

    private fun polygonArea(pts: List<NormPt>): Float {
        if (pts.size < 3) return 0f
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.x * b.y - b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    /**
     * Estimates small page skew/tilt angle (-10°..+10°) using horizontal projection
     * variance on high-contrast dark text pixels. Returns angle to rotate image to straighten it.
     */
    fun estimateDeskewAngle(source: Bitmap): Float {
        return runCatching {
            val maxDim = 260
            val scale = min(maxDim.toFloat() / source.width, maxDim.toFloat() / source.height).coerceAtMost(1f)
            val w = (source.width * scale).roundToInt().coerceAtLeast(40)
            val h = (source.height * scale).roundToInt().coerceAtLeast(40)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source

            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            if (small !== source) small.recycle()

            // Collect dark/ink edge coordinates in inner 80% region
            val ptsX = ArrayList<Float>(1200)
            val ptsY = ArrayList<Float>(1200)
            val startX = (w * 0.10f).toInt()
            val endX = (w * 0.90f).toInt()
            val startY = (h * 0.10f).toInt()
            val endY = (h * 0.90f).toInt()
            val cx = w / 2f
            val cy = h / 2f

            // Sample luminance
            var lumSum = 0L
            var cnt = 0L
            for (y in startY until endY step 2) {
                for (x in startX until endX step 2) {
                    val p = pixels[y * w + x]
                    lumSum += ((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114
                    cnt++
                }
            }
            val avg = if (cnt > 0) (lumSum / (cnt * 1000)).toInt() else 160
            val darkThresh = (avg - 28).coerceIn(50, 180)

            for (y in startY until endY step 2) {
                for (x in startX until endX step 2) {
                    val p = pixels[y * w + x]
                    val l = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                    if (l < darkThresh) {
                        ptsX.add(x - cx)
                        ptsY.add(y - cy)
                    }
                }
            }

            if (ptsX.size < 40) return@runCatching 0f

            // Test angles from -10° to +10° in 0.5° steps; maximize row histogram variance
            var bestAngle = 0f
            var bestScore = -1.0
            val binOffset = h
            val bins = IntArray(h * 2 + 4)

            var deg = -10.0
            while (deg <= 10.0) {
                val rad = Math.toRadians(deg)
                val sinA = kotlin.math.sin(rad).toFloat()
                val cosA = kotlin.math.cos(rad).toFloat()
                bins.fill(0)
                for (i in ptsX.indices) {
                    val ry = (ptsX[i] * sinA + ptsY[i] * cosA).roundToInt() + binOffset
                    if (ry in bins.indices) bins[ry]++
                }
                var score = 0.0
                for (v in bins) {
                    if (v > 0) score += v.toDouble() * v.toDouble()
                }
                if (score > bestScore) {
                    bestScore = score
                    bestAngle = deg.toFloat()
                }
                deg += 0.5
            }

            // Ignore tiny jitter (< 0.8°)
            if (kotlin.math.abs(bestAngle) < 0.8f) 0f else bestAngle
        }.getOrDefault(0f)
    }

    /**
     * Rotates bitmap by arbitrary small deskew angle, filling background with white/border tone.
     */
    fun deskewBitmap(source: Bitmap, angleDeg: Float): Bitmap {
        if (kotlin.math.abs(angleDeg) < 0.5f) return source
        val matrix = Matrix().apply { postRotate(angleDeg) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    suspend fun copyUriToFile(context: Context, uri: Uri, dest: File, maxDim: Int = 3200): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val bmp = decodeSampledBitmapFromUri(context, uri, maxDim) ?: return@runCatching false
                saveBitmapJpeg(bmp, dest, 95)
                bmp.recycle()
                true
            }.getOrDefault(false)
        }

    fun decodeSampledBitmapFromFile(path: String, maxDim: Int = 2800): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        val rotation = runCatching {
            val exif = ExifInterface(path)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        return if (rotation != 0f) {
            val rotated = rotateBitmap(bmp, rotation)
            if (rotated != bmp) bmp.recycle()
            rotated
        } else bmp
    }

    fun decodeSampledBitmapFromUri(context: Context, uri: Uri, maxDim: Int = 3200): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val rotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

        return if (rotation != 0f) {
            val rotated = rotateBitmap(bmp, rotation)
            if (rotated != bmp) bmp.recycle()
            rotated
        } else bmp
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while (largest / inSampleSize > maxDim) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        if (degrees % 360f == 0f) return source
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun flipHorizontal(source: Bitmap): Bitmap {
        val matrix = Matrix().apply { preScale(-1f, 1f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Applies 4-point perspective warp crop with natural aspect preservation,
     * followed by automatic internal wave/curl flattening for bent book pages or sheets.
     * corners order: topLeft, topRight, bottomRight, bottomLeft.
     */
    fun perspectiveCrop(source: Bitmap, corners: List<PointF>, flattenCurve: Boolean = true): Bitmap {
        if (corners.size != 4) return source
        val tl = PointF(corners[0].x * source.width, corners[0].y * source.height)
        val tr = PointF(corners[1].x * source.width, corners[1].y * source.height)
        val br = PointF(corners[2].x * source.width, corners[2].y * source.height)
        val bl = PointF(corners[3].x * source.width, corners[3].y * source.height)

        val widthTop = hypot(tr.x - tl.x, tr.y - tl.y)
        val widthBottom = hypot(br.x - bl.x, br.y - bl.y)
        val heightLeft = hypot(bl.x - tl.x, bl.y - tl.y)
        val heightRight = hypot(br.x - tr.x, br.y - tr.y)

        val maxW = max(widthTop, widthBottom)
        val maxH = max(heightLeft, heightRight)
        val avgW = (widthTop + widthBottom) * 0.5f
        val avgH = (heightLeft + heightRight) * 0.5f
        val aspect = (avgW / avgH.coerceAtLeast(1f)).coerceIn(0.35f, 3.0f)

        val (dstWidth, dstHeight) = if (aspect >= 1f) {
            val wOut = maxW.roundToInt().coerceIn(120, 2800)
            val hOut = (wOut / aspect).roundToInt().coerceIn(120, 2800)
            wOut to hOut
        } else {
            val hOut = maxH.roundToInt().coerceIn(120, 3200)
            val wOut = (hOut * aspect).roundToInt().coerceIn(120, 2600)
            wOut to hOut
        }

        val srcPoints = floatArrayOf(
            tl.x, tl.y,
            tr.x, tr.y,
            br.x, br.y,
            bl.x, bl.y
        )
        val dstPoints = floatArrayOf(
            0f, 0f,
            dstWidth.toFloat(), 0f,
            dstWidth.toFloat(), dstHeight.toFloat(),
            0f, dstHeight.toFloat()
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPoints, 0, dstPoints, 0, 4)
        if (!ok) return source

        val output = Bitmap.createBitmap(dstWidth, dstHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)

        return if (flattenCurve) {
            val flattened = flattenPageWaveMesh(output)
            if (flattened !== output) output.recycle()
            flattened
        } else output
    }

    /**
     * Flattens curved/arched book pages or wavy bent paper rows using column-wise ink-profile
     * cross-correlation + quadratic wave fit + hardware-accelerated Canvas.drawBitmapMesh.
     */
    fun flattenPageWaveMesh(source: Bitmap): Bitmap {
        return runCatching {
            val targetW = 320
            val scale = (targetW.toFloat() / source.width).coerceAtMost(1f)
            val sw = (source.width * scale).roundToInt().coerceAtLeast(64)
            val sh = (source.height * scale).roundToInt().coerceAtLeast(64)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(source, sw, sh, true) else source
            val pixels = IntArray(sw * sh)
            small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            if (small !== source) small.recycle()

            val cols = 16
            val normWave = estimateColumnWaveShifts(pixels, sw, sh, cols) ?: return@runCatching source
            val maxShiftPx = normWave.maxOf { abs(it) } * source.height
            if (maxShiftPx < 4.5f) return@runCatching source

            val rowsMesh = 8
            val verts = FloatArray((cols + 1) * (rowsMesh + 1) * 2)
            val wF = source.width.toFloat()
            val hF = source.height.toFloat()
            var ptr = 0
            for (r in 0..rowsMesh) {
                val v = r.toFloat() / rowsMesh
                // Taper slightly at extreme top/bottom edges while straightening interior text lines cleanly
                val edgeWeight = 1f - 0.15f * (2f * v - 1f) * (2f * v - 1f)
                for (c in 0..cols) {
                    val u = c.toFloat() / cols
                    val shiftY = normWave[c] * hF * edgeWeight
                    verts[ptr++] = u * wF
                    verts[ptr++] = (v * hF + shiftY).coerceIn(-hF * 0.08f, hF * 1.08f)
                }
            }

            val flatOut = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(flatOut)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmapMesh(source, cols, rowsMesh, verts, 0, null, 0, paint)
            flatOut
        }.getOrDefault(source)
    }

    /**
     * Measures smooth normalized vertical curvature (positive/negative Y shift per column 0..cols)
     * across text strips so curved book pages/bent paper can be flattened straight.
     */
    internal fun estimateColumnWaveShifts(pixels: IntArray, w: Int, h: Int, cols: Int = 16): FloatArray? {
        if (w < cols * 4 || h < 48) return null
        val y0 = (h * 0.10f).toInt()
        val y1 = (h * 0.90f).toInt()
        val profH = y1 - y0
        if (profH < 24) return null

        // Compute dark-ink vertical profiles for each strip
        val stripProfiles = Array(cols) { FloatArray(profH) }
        val stripW = (w * 0.84f / cols).toInt().coerceAtLeast(3)
        val xStart = (w * 0.08f).toInt()

        for (c in 0 until cols) {
            val sx0 = xStart + c * stripW
            val sx1 = min(w - 1, sx0 + stripW)
            var sumMean = 0f
            val prof = stripProfiles[c]
            for (py in 0 until profH) {
                val row = (y0 + py) * w
                var ink = 0f
                for (x in sx0 until sx1) {
                    val p = pixels[row + x]
                    val l = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                    ink += (255 - l).coerceAtLeast(0)
                }
                val valF = ink / max(1, sx1 - sx0)
                prof[py] = valF
                sumMean += valF
            }
            val mean = sumMean / profH
            var energy = 0f
            for (py in 0 until profH) {
                prof[py] = (prof[py] - mean).coerceAtLeast(0f)
                energy += prof[py] * prof[py]
            }
            if (energy < 1e-2f) return null
        }

        // Track relative vertical shifts between adjacent strips
        val maxLag = max(6, (h * 0.055f).toInt())
        val rawY = FloatArray(cols)
        for (c in 1 until cols) {
            val prev = stripProfiles[c - 1]
            val curr = stripProfiles[c]
            var bestLag = 0
            var bestCorr = -1.0
            for (lag in -maxLag..maxLag) {
                var corr = 0.0
                for (py in maxLag until profH - maxLag) {
                    corr += prev[py] * curr[py - lag]
                }
                if (corr > bestCorr) {
                    bestCorr = corr
                    bestLag = lag
                }
            }
            rawY[c] = rawY[c - 1] + bestLag
        }

        // Remove linear slope (keep ONLY curved bow/wave, not overall linear rotation)
        val firstY = rawY[0]
        val lastY = rawY[cols - 1]
        val curved = FloatArray(cols)
        for (c in 0 until cols) {
            val linear = firstY + (lastY - firstY) * (c.toFloat() / (cols - 1))
            curved[c] = rawY[c] - linear
        }

        // Smooth & fit to (cols + 1) mesh boundary nodes
        val smooth = FloatArray(cols + 1)
        for (c in 0..cols) {
            val idx = c.coerceIn(0, cols - 1)
            val prev = curved[(idx - 1).coerceAtLeast(0)]
            val next = curved[(idx + 1).coerceAtMost(cols - 1)]
            // Negative sign shifts source sampling coordinate to counter-warp the curve back to flat!
            smooth[c] = -((prev + curved[idx] * 2f + next) / 4f) / h.toFloat()
        }
        val peak = smooth.maxOf { abs(it) }
        return if (peak * h >= 1.5f && peak < 0.07f) smooth else null
    }

    /**
     * Coons-Patch 24x24 curved document boundary flattening + perspective warp + wave straightening.
     * Curve bow values are normalized inward/outward mid-edge offsets (-0.12..+0.12):
     * - topBow > 0 means middle of top edge bows downward (concave), < 0 means upward arch (convex).
     * - bottomBow > 0 means middle of bottom edge bows downward, < 0 means upward.
     * - leftBow / rightBow > 0 bows rightward, < 0 bows leftward.
     */
    fun perspectiveCropWithCurve(
        source: Bitmap,
        corners: List<PointF>,
        topBow: Float = 0f,
        bottomBow: Float = 0f,
        leftBow: Float = 0f,
        rightBow: Float = 0f,
        flattenWave: Boolean = true
    ): Bitmap {
        if (corners.size != 4) return source
        val hasCurve = abs(topBow) >= 0.004f || abs(bottomBow) >= 0.004f ||
            abs(leftBow) >= 0.004f || abs(rightBow) >= 0.004f
        if (!hasCurve) return perspectiveCrop(source, corners, flattenCurve = flattenWave)

        // First warp curved boundary onto source-aligned intermediate canvas using inverse Coons Patch,
        // or directly render destination mesh using perspectiveCrop after flattening curved boundaries!
        val tl = PointF(corners[0].x * source.width, corners[0].y * source.height)
        val tr = PointF(corners[1].x * source.width, corners[1].y * source.height)
        val br = PointF(corners[2].x * source.width, corners[2].y * source.height)
        val bl = PointF(corners[3].x * source.width, corners[3].y * source.height)

        // First apply straight perspective warp to rectangular output
        val straight = perspectiveCrop(source, corners, flattenCurve = false)
        val wF = straight.width.toFloat()
        val hF = straight.height.toFloat()

        val cols = 20
        val rows = 20
        val verts = FloatArray((cols + 1) * (rows + 1) * 2)
        // Map curved source edges (parabolic mid-edge bow) back to flat destination grid
        var ptr = 0
        for (r in 0..rows) {
            val v = r.toFloat() / rows
            for (c in 0..cols) {
                val u = c.toFloat() / cols
                val archU = 4f * u * (1f - u)
                val archV = 4f * v * (1f - v)
                // Notice: if top edge bowed down (topBow > 0), moving destination vertices UP pulls it straight!
                val dy = -(topBow * (1f - v) + bottomBow * v) * archU * hF
                val dx = -(leftBow * (1f - u) + rightBow * u) * archV * wF
                verts[ptr++] = (u * wF + dx).coerceIn(-wF * 0.1f, wF * 1.1f)
                verts[ptr++] = (v * hF + dy).coerceIn(-hF * 0.1f, hF * 1.1f)
            }
        }

        val coonsOut = Bitmap.createBitmap(straight.width, straight.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(coonsOut)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmapMesh(straight, cols, rows, verts, 0, null, 0, paint)
        straight.recycle()

        return if (flattenWave) {
            val waved = flattenPageWaveMesh(coonsOut)
            if (waved !== coonsOut) coonsOut.recycle()
            waved
        } else coonsOut
    }

    /**
     * Removes light gray or pastel pre-printed watermarks (e.g. "DRAFT", "BẢN SAO") from a page
     * while preserving dark crisp text & lines.
     */
    fun removeLightWatermark(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        removeLightWatermarkPixels(pixels, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    internal fun removeLightWatermarkPixels(pixels: IntArray, w: Int, h: Int) {
        // Normalize paper background first so illumination is uniform
        normalizeIlluminationOnlyPixels(pixels, w, h)

        val whiteArgb = (0xFF shl 24) or 0xFFFFFF
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val luma = (r * 299 + g * 587 + b * 114) / 1000
            val chroma = maxC - minC

            // Light gray watermark (luma >= 150) or light pastel colored stamp/watermark (luma >= 130 && chroma >= 22)
            val isWatermark = (luma >= 150) || (luma >= 130 && chroma >= 22 && minC >= 95)
            if (isWatermark) {
                pixels[i] = whiteArgb
            } else if (luma < 120) {
                // Keep real dark ink crisp & readable
                val scale = (luma * 0.85f / luma.coerceAtLeast(1)).coerceIn(0f, 1f)
                val nr = (r * scale).roundToInt().coerceIn(0, 255)
                val ng = (g * scale).roundToInt().coerceIn(0, 255)
                val nb = (b * scale).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    /**
     * Converts a photographed handwritten signature on white/gray paper into a clean
     * transparent-background PNG bitmap (bright paper -> alpha=0, ink strokes kept crisp).
     */
    fun extractCleanSignatureFromPhoto(source: Bitmap): Bitmap {
        val maxSide = 1200
        val scale = min(maxSide.toFloat() / source.width, maxSide.toFloat() / source.height).coerceAtMost(1f)
        val w = (source.width * scale).roundToInt().coerceAtLeast(16)
        val h = (source.height * scale).roundToInt().coerceAtLeast(16)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        if (bmp !== source) bmp.recycle()

        normalizeIlluminationOnlyPixels(pixels, w, h)

        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val p = pixels[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val luma = (r * 299 + g * 587 + b * 114) / 1000
                if (luma >= 188) {
                    pixels[row + x] = Color.TRANSPARENT
                } else {
                    val alpha = if (luma <= 125) 255 else (((188 - luma) * 255) / 63).coerceIn(0, 255)
                    pixels[row + x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
                    if (alpha > 40) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
        }

        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        full.setPixels(pixels, 0, w, 0, 0, w, h)
        if (maxX <= minX || maxY <= minY) return full

        // Tight crop around ink strokes with small padding
        val pad = 12
        val cx = (minX - pad).coerceAtLeast(0)
        val cy = (minY - pad).coerceAtLeast(0)
        val cw = (maxX + pad - cx + 1).coerceAtMost(w - cx)
        val ch = (maxY + pad - cy + 1).coerceAtMost(h - cy)
        val cropped = Bitmap.createBitmap(full, cx, cy, cw, ch)
        if (cropped !== full) full.recycle()
        return cropped
    }

    /**
     * Normalizes local paper illumination ONLY (without heavy gamma darkening) so ink gaps stay open.
     */
    internal fun normalizeIlluminationOnlyPixels(pixels: IntArray, w: Int, h: Int) {
        if (w < 16 || h < 16) return
        val tile = max(10, min(w, h) / 40)
        val gw = ((w + tile - 1) / tile).coerceAtLeast(2)
        val gh = ((h + tile - 1) / tile).coerceAtLeast(2)
        val bgR = FloatArray(gw * gh)
        val bgG = FloatArray(gw * gh)
        val bgB = FloatArray(gw * gh)
        val rHist = IntArray(256)
        val gHist = IntArray(256)
        val bHist = IntArray(256)

        for (ty in 0 until gh) {
            val y0 = ty * tile
            val y1 = min(h, y0 + tile)
            for (tx in 0 until gw) {
                val x0 = tx * tile
                val x1 = min(w, x0 + tile)
                rHist.fill(0); gHist.fill(0); bHist.fill(0)
                var cnt = 0
                var y = y0
                while (y < y1) {
                    val row = y * w
                    var x = x0
                    while (x < x1) {
                        val p = pixels[row + x]
                        rHist[(p shr 16) and 0xFF]++
                        gHist[(p shr 8) and 0xFF]++
                        bHist[p and 0xFF]++
                        cnt++
                        x += 2
                    }
                    y += 2
                }
                val target = (cnt * 0.90f).toInt().coerceAtLeast(1)
                fun pct(hist: IntArray): Float {
                    var acc = 0
                    for (v in 0..255) { acc += hist[v]; if (acc >= target) return v.toFloat() }
                    return 255f
                }
                val gi = ty * gw + tx
                bgR[gi] = pct(rHist); bgG[gi] = pct(gHist); bgB[gi] = pct(bHist)
            }
        }

        fun smooth(arr: FloatArray): FloatArray {
            val out = FloatArray(arr.size)
            for (y in 0 until gh) {
                for (x in 0 until gw) {
                    var s = 0f
                    for (dy in -1..1) for (dx in -1..1) {
                        s += arr[(y + dy).coerceIn(0, gh - 1) * gw + (x + dx).coerceIn(0, gw - 1)]
                    }
                    out[y * gw + x] = s / 9f
                }
            }
            return out
        }
        val sR = smooth(smooth(bgR))
        val sG = smooth(smooth(bgG))
        val sB = smooth(smooth(bgB))

        for (y in 0 until h) {
            val fy = (y.toFloat() / tile) - 0.5f
            val ty0 = fy.toInt().coerceIn(0, gh - 1)
            val ty1 = (ty0 + 1).coerceIn(0, gh - 1)
            val wy = (fy - ty0).coerceIn(0f, 1f)
            val row = y * w
            for (x in 0 until w) {
                val fx = (x.toFloat() / tile) - 0.5f
                val tx0 = fx.toInt().coerceIn(0, gw - 1)
                val tx1 = (tx0 + 1).coerceIn(0, gw - 1)
                val wx = (fx - tx0).coerceIn(0f, 1f)
                val i00 = ty0 * gw + tx0; val i10 = ty0 * gw + tx1
                val i01 = ty1 * gw + tx0; val i11 = ty1 * gw + tx1
                fun bl(a: FloatArray): Float =
                    (a[i00] + (a[i10] - a[i00]) * wx).let { top ->
                        top + (a[i01] + (a[i11] - a[i01]) * wx - top) * wy
                    }
                val idx = row + x
                val p = pixels[idx]
                val nr = (((p shr 16) and 0xFF) * (250f / bl(sR).coerceAtLeast(48f))).roundToInt().coerceIn(0, 255)
                val ng = (((p shr 8) and 0xFF) * (250f / bl(sG).coerceAtLeast(48f))).roundToInt().coerceIn(0, 255)
                val nb = ((p and 0xFF) * (250f / bl(sB).coerceAtLeast(48f))).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    /**
     * Applies document enhancement filters with chroma-aware color fidelity, true Sauvola B&W,
     * and high-impact custom studio adjustments (exposure gamma, S-curve contrast, saturation,
     * luminance sharpness, and color temperature warmth).
     */
    fun applyFilter(
        source: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0f,     // -80..80
        contrast: Float = 1f,       // 0.4..2.4
        saturation: Float = 1f,     // 0.0..2.2
        sharpness: Float = 0f,      // 0.0..2.0
        warmth: Float = 0f          // -50..50
    ): Bitmap {
        val w = source.width
        val h = source.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

        val hasCustomAdj = brightness != 0f || contrast != 1f || saturation != 1f || sharpness > 0.02f || warmth != 0f
        if (filter == ScanFilter.ORIGINAL && !hasCustomAdj) {
            val canvas = Canvas(output)
            canvas.drawBitmap(source, 0f, 0f, null)
            return output
        }

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val isBwThresholdFilter = filter == ScanFilter.BLACK_WHITE || filter == ScanFilter.HIGH_CONTRAST_BW
        if (isBwThresholdFilter) {
            normalizeIlluminationOnlyPixels(pixels, w, h)
            applyBwPassPixels(pixels, w, h, filter, brightness, contrast, sharpness, warmth)
        } else {
            applyBaseFilterPixels(pixels, w, h, filter)
            if (hasCustomAdj) {
                applyCustomAdjustmentsPixels(
                    pixels = pixels,
                    w = w,
                    h = h,
                    brightness = brightness,
                    contrast = contrast,
                    saturation = saturation,
                    sharpness = sharpness,
                    warmth = warmth
                )
            }
        }

        output.setPixels(pixels, 0, w, 0, 0, w, h)
        return output
    }

    /**
     * Pre-normalizes local lighting once so live B&W slider previews only re-run fast Sauvola thresholding.
     */
    fun normalizeIllumination(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        normalizeIlluminationOnlyPixels(pixels, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Runs only fast B&W thresholding & unsharp on an already illumination-normalized preview bitmap (<10ms).
     */
    fun applyBwFromNormalized(
        normalizedSource: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f,
        sharpness: Float = 0f,
        warmth: Float = 0f
    ): Bitmap {
        val w = normalizedSource.width
        val h = normalizedSource.height
        val pixels = IntArray(w * h)
        normalizedSource.getPixels(pixels, 0, w, 0, 0, w, h)
        applyBwPassPixels(pixels, w, h, filter, brightness, contrast, sharpness, warmth)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun applyBwPassPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        sharpness: Float,
        warmth: Float
    ) {
        val highContrast = filter == ScanFilter.HIGH_CONTRAST_BW
        val baseSharp = if (highContrast) 0.78f else 0.45f
        val baseK = if (highContrast) 0.14f else 0.24f
        val baseShift = if (highContrast) 16f else 0f
        val blackVal = if (highContrast) 0 else 10

        val sharpAmt = (baseSharp + (contrast - 1f) * 0.35f + sharpness * 0.45f).coerceIn(0.15f, 1.60f)
        unsharpMaskPixels(pixels, w, h, amount = sharpAmt, noiseGate = 7)
        applyAdaptiveBwPixels(
            pixels = pixels,
            w = w,
            h = h,
            kSauvola = (baseK - (contrast - 1f) * 0.08f).coerceIn(0.05f, 0.42f),
            thresholdShift = -brightness * 0.58f + baseShift,
            blackLevel = blackVal
        )
        if (abs(warmth) > 0.5f) {
            applyCustomAdjustmentsPixels(
                pixels, w, h,
                brightness = 0f, contrast = 1f, saturation = 1f, sharpness = 0f, warmth = warmth
            )
        }
    }

    /**
     * Runs only the base preset filter on [source] (ideal for caching live preview before interactive slider edits).
     */
    fun applyBaseFilter(source: Bitmap, filter: ScanFilter): Bitmap {
        val w = source.width
        val h = source.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (filter == ScanFilter.ORIGINAL) {
            Canvas(output).drawBitmap(source, 0f, 0f, null)
            return output
        }
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        applyBaseFilterPixels(pixels, w, h, filter)
        output.setPixels(pixels, 0, w, 0, 0, w, h)
        return output
    }

    /**
     * Runs only fast interactive adjustments on an already base-filtered preview bitmap (<12ms on preview sizes).
     */
    fun applyCustomAdjustments(
        source: Bitmap,
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        sharpness: Float = 0f,
        warmth: Float = 0f
    ): Bitmap {
        val w = source.width
        val h = source.height
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (brightness == 0f && contrast == 1f && saturation == 1f && sharpness <= 0.02f && warmth == 0f) {
            Canvas(output).drawBitmap(source, 0f, 0f, null)
            return output
        }
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        applyCustomAdjustmentsPixels(pixels, w, h, brightness, contrast, saturation, sharpness, warmth)
        output.setPixels(pixels, 0, w, 0, 0, w, h)
        return output
    }

    private fun applyBaseFilterPixels(pixels: IntArray, w: Int, h: Int, filter: ScanFilter) {
        when (filter) {
            ScanFilter.ORIGINAL -> Unit
            ScanFilter.MAGIC_COLOR -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 1.16f,
                    sharpenAmount = 0.85f,
                    whiteSnap = 0.78f,
                    inkBoost = 1.46f,
                    vibrance = 0.30f,
                    paperWhiteFloor = 255,
                    chromaProtect = true
                )
            }
            ScanFilter.VIVID_COLOR -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 1.32f,
                    sharpenAmount = 0.96f,
                    whiteSnap = 0.75f,
                    inkBoost = 1.56f,
                    vibrance = 0.45f,
                    paperWhiteFloor = 255,
                    chromaProtect = true
                )
            }
            ScanFilter.SOFT_TONE -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 0.94f,
                    sharpenAmount = 0.52f,
                    whiteSnap = 0.83f,
                    inkBoost = 1.24f,
                    vibrance = 0.10f,
                    paperWhiteFloor = 246,
                    warmTint = 10f,
                    chromaProtect = true
                )
            }
            ScanFilter.WHITEBOARD -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 1.42f,
                    sharpenAmount = 1.05f,
                    whiteSnap = 0.68f,
                    inkBoost = 1.65f,
                    vibrance = 0.55f,
                    paperWhiteFloor = 255,
                    chromaProtect = true
                )
            }
            ScanFilter.BLACK_WHITE -> {
                normalizeIlluminationOnlyPixels(pixels, w, h)
                unsharpMaskPixels(pixels, w, h, amount = 0.45f, noiseGate = 7)
                applyAdaptiveBwPixels(pixels, w, h, kSauvola = 0.24f, thresholdShift = 0f, blackLevel = 10)
            }
            ScanFilter.HIGH_CONTRAST_BW -> {
                normalizeIlluminationOnlyPixels(pixels, w, h)
                unsharpMaskPixels(pixels, w, h, amount = 0.78f, noiseGate = 6)
                applyAdaptiveBwPixels(pixels, w, h, kSauvola = 0.14f, thresholdShift = 16f, blackLevel = 0)
            }
            ScanFilter.GRAYSCALE -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 0f,
                    sharpenAmount = 0.80f,
                    whiteSnap = 0.79f,
                    inkBoost = 1.44f,
                    chromaProtect = false
                )
            }
            ScanFilter.SHARP_ECO -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 0.40f,
                    sharpenAmount = 1.08f,
                    whiteSnap = 0.71f,
                    inkBoost = 1.22f,
                    chromaProtect = true,
                    ecoLighten = true
                )
            }
            ScanFilter.WARM_SEPIA -> {
                enhanceDocumentScanPixels(
                    pixels = pixels, w = w, h = h,
                    saturation = 0f,
                    sharpenAmount = 0.76f,
                    whiteSnap = 0.81f,
                    inkBoost = 1.38f,
                    chromaProtect = false
                )
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val l = (p shr 16) and 0xFF
                    val r = (l * 1.02f + 8f).roundToInt().coerceIn(26, 252)
                    val g = (l * 0.92f + 4f).roundToInt().coerceIn(20, 236)
                    val b = (l * 0.74f).roundToInt().coerceIn(12, 202)
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            ScanFilter.INVERT -> {
                normalizeIlluminationOnlyPixels(pixels, w, h)
                unsharpMaskPixels(pixels, w, h, amount = 0.65f, noiseGate = 7)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = (255 - ((p shr 16) and 0xFF)).let { ((it - 128) * 1.15f + 128).roundToInt().coerceIn(14, 248) }
                    val g = (255 - ((p shr 8) and 0xFF)).let { ((it - 128) * 1.15f + 128).roundToInt().coerceIn(14, 248) }
                    val b = (255 - (p and 0xFF)).let { ((it - 128) * 1.15f + 128).roundToInt().coerceIn(18, 252) }
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            ScanFilter.CUSTOM -> {
                // Clean illumination normalization only — retains full highlight/midtone/color headroom for custom sliders
                normalizeIlluminationOnlyPixels(pixels, w, h)
                unsharpMaskPixels(pixels, w, h, amount = 0.35f, noiseGate = 8)
            }
        }
    }

    /**
     * Applies noticeable, studio-grade interactive adjustments:
     * - Brightness (-80..80): midtone gamma + soft exposure lift (deepens faint ink OR lifts overall exposure clearly)
     * - Contrast (0.4..2.4): smooth pivot stretch + S-curve crispness
     * - Warmth (-50..50): daylight cool <-> warm paper white-point shift
     * - Saturation (0.0..2.2): color richness / clean monochrome
     * - Sharpness (0.0..2.0): crisp low-gate luminance unsharp mask
     */
    internal fun applyCustomAdjustmentsPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        sharpness: Float = 0f,
        warmth: Float = 0f
    ) {
        val applyTone = abs(brightness) > 0.25f || abs(contrast - 1f) > 0.01f
        val toneLut = if (applyTone) {
            IntArray(256) { v ->
                var n = v / 255f
                if (abs(brightness) > 0.25f) {
                    val bNorm = (brightness / 80f).coerceIn(-1f, 1f)
                    val gamma = 2.0.pow((-bNorm * 1.18).toDouble()).toFloat()
                    n = n.pow(gamma)
                    n = (n + bNorm * 0.14f).coerceIn(0f, 1f)
                }
                if (abs(contrast - 1f) > 0.01f) {
                    val c = contrast.coerceIn(0.35f, 2.6f)
                    val lin = ((n - 0.52f) * c + 0.52f).coerceIn(0f, 1f)
                    n = if (c > 1f) {
                        val sCurve = n * n * (3f - 2f * n)
                        val mix = ((c - 1f) / 1.4f).coerceIn(0f, 0.35f)
                        (lin * (1f - mix) + sCurve * mix).coerceIn(0f, 1f)
                    } else {
                        lin
                    }
                }
                (n * 255f).roundToInt().coerceIn(0, 255)
            }
        } else null

        val applySat = abs(saturation - 1f) > 0.01f
        val applyWarmth = abs(warmth) > 0.25f
        val warmNorm = (warmth / 50f).coerceIn(-1f, 1f)

        if (toneLut != null || applySat || applyWarmth) {
            for (i in pixels.indices) {
                val p = pixels[i]
                var r = (p shr 16) and 0xFF
                var g = (p shr 8) and 0xFF
                var b = p and 0xFF

                if (toneLut != null) {
                    r = toneLut[r]
                    g = toneLut[g]
                    b = toneLut[b]
                }

                var rf = r.toFloat()
                var gf = g.toFloat()
                var bf = b.toFloat()

                if (applyWarmth) {
                    val lumaWeight = ((rf * 0.299f + gf * 0.587f + bf * 0.114f) / 255f).coerceIn(0.20f, 1f)
                    rf = (rf + warmNorm * 34f * lumaWeight).coerceIn(0f, 255f)
                    gf = (gf + warmNorm * 8f * lumaWeight).coerceIn(0f, 255f)
                    bf = (bf - warmNorm * 38f * lumaWeight).coerceIn(0f, 255f)
                }

                if (applySat) {
                    val gray = rf * 0.299f + gf * 0.587f + bf * 0.114f
                    val sat = saturation.coerceIn(0f, 2.5f)
                    rf = (gray + (rf - gray) * sat).coerceIn(0f, 255f)
                    gf = (gray + (gf - gray) * sat).coerceIn(0f, 255f)
                    bf = (gray + (bf - gray) * sat).coerceIn(0f, 255f)
                }

                pixels[i] = (0xFF shl 24) or
                    (rf.roundToInt().coerceIn(0, 255) shl 16) or
                    (gf.roundToInt().coerceIn(0, 255) shl 8) or
                    bf.roundToInt().coerceIn(0, 255)
            }
        }

        if (sharpness > 0.04f) {
            val gate = if (sharpness > 0.7f) 3 else 5
            unsharpMaskPixels(pixels, w, h, amount = (sharpness * 1.15f).coerceIn(0f, 2.3f), noiseGate = gate)
        }
    }

    /**
     * Local paper illumination normalization + chroma-preserving document enhancement + vibrance + unsharp mask.
     */
    internal fun enhanceDocumentScanPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        saturation: Float,
        sharpenAmount: Float,
        whiteSnap: Float,
        inkBoost: Float,
        vibrance: Float = 0f,
        paperWhiteFloor: Int = 255,
        warmTint: Float = 0f,
        chromaProtect: Boolean = true,
        ecoLighten: Boolean = false
    ) {
        if (w < 16 || h < 16) return
        val tile = max(12, min(w, h) / 28)
        val gw = ((w + tile - 1) / tile).coerceAtLeast(2)
        val gh = ((h + tile - 1) / tile).coerceAtLeast(2)
        val bgR = FloatArray(gw * gh)
        val bgG = FloatArray(gw * gh)
        val bgB = FloatArray(gw * gh)
        val bgL = FloatArray(gw * gh)

        val lHist = IntArray(256)
        val rHist = IntArray(256)
        val gHist = IntArray(256)
        val bHist = IntArray(256)

        // 1. Estimate 92nd-percentile bright paper color inside each local tile (ignores dark ink)
        for (ty in 0 until gh) {
            val y0 = ty * tile
            val y1 = min(h, y0 + tile)
            for (tx in 0 until gw) {
                val x0 = tx * tile
                val x1 = min(w, x0 + tile)
                lHist.fill(0)
                rHist.fill(0)
                gHist.fill(0)
                bHist.fill(0)
                var cnt = 0
                val stepY = if (y1 - y0 > 12) 2 else 1
                val stepX = if (x1 - x0 > 12) 2 else 1
                var y = y0
                while (y < y1) {
                    val row = y * w
                    var x = x0
                    while (x < x1) {
                        val p = pixels[row + x]
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        val l = (r * 299 + g * 587 + b * 114) / 1000
                        rHist[r]++
                        gHist[g]++
                        bHist[b]++
                        lHist[l]++
                        cnt++
                        x += stepX
                    }
                    y += stepY
                }
                val target = (cnt * 0.92f).toInt().coerceAtLeast(1)
                fun pct(hist: IntArray): Float {
                    var acc = 0
                    for (v in 0..255) {
                        acc += hist[v]
                        if (acc >= target) return v.toFloat()
                    }
                    return 255f
                }
                val gi = ty * gw + tx
                bgR[gi] = pct(rHist)
                bgG[gi] = pct(gHist)
                bgB[gi] = pct(bHist)
                bgL[gi] = pct(lHist)
            }
        }

        // 2. Smooth background envelope (3x3 max bridge over dark photos/headers, then 3x box smooth)
        fun max3x3(arr: FloatArray): FloatArray {
            val out = FloatArray(arr.size)
            for (y in 0 until gh) {
                for (x in 0 until gw) {
                    var m = 0f
                    for (dy in -1..1) {
                        val ny = (y + dy).coerceIn(0, gh - 1)
                        for (dx in -1..1) {
                            val nx = (x + dx).coerceIn(0, gw - 1)
                            val v = arr[ny * gw + nx]
                            if (v > m) m = v
                        }
                    }
                    out[y * gw + x] = m
                }
            }
            return out
        }
        fun smooth3x3(arr: FloatArray): FloatArray {
            val out = FloatArray(arr.size)
            for (y in 0 until gh) {
                for (x in 0 until gw) {
                    var s = 0f
                    for (dy in -1..1) {
                        val ny = (y + dy).coerceIn(0, gh - 1)
                        for (dx in -1..1) {
                            val nx = (x + dx).coerceIn(0, gw - 1)
                            s += arr[ny * gw + nx]
                        }
                    }
                    out[y * gw + x] = s / 9f
                }
            }
            return out
        }

        val sR = smooth3x3(smooth3x3(smooth3x3(max3x3(bgR))))
        val sG = smooth3x3(smooth3x3(smooth3x3(max3x3(bgG))))
        val sB = smooth3x3(smooth3x3(smooth3x3(max3x3(bgB))))
        val sL = smooth3x3(smooth3x3(smooth3x3(max3x3(bgL))))

        val whiteCeiling = paperWhiteFloor / 255f

        // 3. Per-pixel local illumination division + chroma-aware paper whitening + vibrance + ink clarity
        for (y in 0 until h) {
            val fy = (y.toFloat() / tile) - 0.5f
            val ty0 = fy.toInt().coerceIn(0, gh - 1)
            val ty1 = (ty0 + 1).coerceIn(0, gh - 1)
            val wy = (fy - ty0).coerceIn(0f, 1f)
            val row = y * w

            for (x in 0 until w) {
                val fx = (x.toFloat() / tile) - 0.5f
                val tx0 = fx.toInt().coerceIn(0, gw - 1)
                val tx1 = (tx0 + 1).coerceIn(0, gw - 1)
                val wx = (fx - tx0).coerceIn(0f, 1f)

                val i00 = ty0 * gw + tx0
                val i10 = ty0 * gw + tx1
                val i01 = ty1 * gw + tx0
                val i11 = ty1 * gw + tx1

                fun bilerp(a: FloatArray): Float {
                    val top = a[i00] + (a[i10] - a[i00]) * wx
                    val bot = a[i01] + (a[i11] - a[i01]) * wx
                    return top + (bot - top) * wy
                }

                val lBg = bilerp(sL).coerceAtLeast(45f)
                val rBg = bilerp(sR).coerceAtLeast(45f)
                val gBg = bilerp(sG).coerceAtLeast(45f)
                val bBg = bilerp(sB).coerceAtLeast(45f)

                val idx = row + x
                val p = pixels[idx]
                val r = ((p shr 16) and 0xFF).toFloat()
                val g = ((p shr 8) and 0xFF).toFloat()
                val b = (p and 0xFF).toFloat()

                // Blend 65% white-balanced channel division + 35% luminance division
                val lGain = 252f / lBg
                val rNorm = (r * (0.65f * (252f / rBg) + 0.35f * lGain)).coerceIn(0f, 255f)
                val gNorm = (g * (0.65f * (252f / gBg) + 0.35f * lGain)).coerceIn(0f, 255f)
                val bNorm = (b * (0.65f * (252f / bBg) + 0.35f * lGain)).coerceIn(0f, 255f)

                // Preserve colorful highlighters, red seals & blue pen ink instead of bleaching them white
                val maxN = max(rNorm, max(gNorm, bNorm))
                val minN = min(rNorm, min(gNorm, bNorm))
                val pixelChroma = if (maxN > 8f) (maxN - minN) / maxN else 0f
                val colorProtectStrength = if (chromaProtect) ((pixelChroma - 0.12f) / 0.18f).coerceIn(0f, 1f) else 0f

                val lum = (rNorm * 0.299f + gNorm * 0.587f + bNorm * 0.114f) / 255f
                val neutralTargetLum = if (lum >= whiteSnap) {
                    val t = ((lum - whiteSnap) / (1f - whiteSnap).coerceAtLeast(0.05f)).coerceIn(0f, 1f)
                    val smooth = t * t * (3f - 2f * t)
                    whiteSnap + (1f - whiteSnap) * (0.65f + 0.35f * smooth).coerceAtMost(1f)
                } else {
                    val norm = (lum / whiteSnap).coerceIn(0f, 1f)
                    val boosted = norm.toDouble().pow(inkBoost.toDouble()).toFloat()
                    (boosted * whiteSnap).coerceIn(0f, 1f)
                }

                // For chromatic strokes/highlighters, gently enrich contrast without blowing out luminance
                val colorTargetLum = (lum.toDouble().pow((inkBoost * 0.65f + 0.35f).toDouble()).toFloat())
                    .coerceIn(0f, 0.96f)
                val blendedLum = neutralTargetLum * (1f - colorProtectStrength) + colorTargetLum * colorProtectStrength

                // Snap only neutral near-white paper margins (> 0.89) cleanly to paperWhiteFloor
                var finalLum = if (blendedLum > 0.89f && colorProtectStrength < 0.25f) whiteCeiling else blendedLum.coerceAtMost(whiteCeiling)
                if (ecoLighten && finalLum < 0.72f) {
                    finalLum = (finalLum * 0.78f + 0.14f).coerceIn(0.14f, whiteCeiling)
                }

                val scale = if (lum > 0.01f) (finalLum / lum) else 1f
                var rOut = (rNorm * scale).coerceIn(0f, 255f)
                var gOut = (gNorm * scale).coerceIn(0f, 255f)
                var bOut = (bNorm * scale).coerceIn(0f, 255f)

                val effectiveSat = if (vibrance > 0.01f && saturation > 0.1f) {
                    saturation + vibrance * (1f - pixelChroma * 0.55f)
                } else {
                    saturation
                }
                if (abs(effectiveSat - 1f) > 0.01f) {
                    val gray = rOut * 0.299f + gOut * 0.587f + bOut * 0.114f
                    rOut = (gray + (rOut - gray) * effectiveSat).coerceIn(0f, 255f)
                    gOut = (gray + (gOut - gray) * effectiveSat).coerceIn(0f, 255f)
                    bOut = (gray + (bOut - gray) * effectiveSat).coerceIn(0f, 255f)
                }

                if (abs(warmTint) > 0.1f) {
                    val hiWeight = ((rOut * 0.3f + gOut * 0.59f + bOut * 0.11f) / 255f).coerceIn(0.15f, 1f)
                    rOut = (rOut + warmTint * 0.4f * hiWeight).coerceIn(0f, 255f)
                    bOut = (bOut - warmTint * 0.9f * hiWeight).coerceIn(0f, 255f)
                }

                pixels[idx] = (0xFF shl 24) or
                    (rOut.roundToInt().coerceIn(0, 255) shl 16) or
                    (gOut.roundToInt().coerceIn(0, 255) shl 8) or
                    bOut.roundToInt().coerceIn(0, 255)
            }
        }

        // 4. Crisp 3x3 unsharp mask on luminance
        if (sharpenAmount > 0.05f) {
            unsharpMaskPixels(pixels, w, h, sharpenAmount, noiseGate = 8)
        }
    }

    /**
     * Fast 3-row sliding unsharp mask on luminance, preserving color ratios while crisping text edges.
     */
    internal fun unsharpMaskPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        amount: Float = 0.85f,
        noiseGate: Int = 10
    ) {
        if (w < 3 || h < 3) return
        val luma = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            luma[i] = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = luma[idx]
                val avg = (
                    luma[idx - w - 1] + luma[idx - w] + luma[idx - w + 1] +
                        luma[idx - 1] + c + luma[idx + 1] +
                        luma[idx + w - 1] + luma[idx + w] + luma[idx + w + 1]
                    ) / 9
                val diff = c - avg
                if (abs(diff) < noiseGate) continue
                val delta = (diff * amount).roundToInt()
                val p = pixels[idx]
                val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
                val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
                val b = ((p and 0xFF) + delta).coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    /**
     * True Integral-Image Sauvola local adaptive threshold:
     * Uses BOTH local mean AND local standard deviation inside a tight ~20px window
     * so small text & Vietnamese diacritics stay crisp with open inner loops ('e','a','o'),
     * blank margins stay spotless 255 white, and solid dark headers never turn hollow.
     */
    internal fun applyAdaptiveBwPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        kSauvola: Float = 0.24f,
        thresholdShift: Float = 0f,
        blackLevel: Int = 10
    ) {
        if (w < 4 || h < 4) return
        val iw = w + 1
        val integral = LongArray(iw * (h + 1))
        val integralSq = LongArray(iw * (h + 1))
        val luma = IntArray(w * h)

        for (y in 0 until h) {
            var rowSum = 0L
            var rowSqSum = 0L
            val pRow = y * w
            val iRow = (y + 1) * iw
            val prevRow = y * iw
            for (x in 0 until w) {
                val p = pixels[pRow + x]
                val l = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                luma[pRow + x] = l
                rowSum += l
                rowSqSum += l.toLong() * l.toLong()
                integral[iRow + x + 1] = integral[prevRow + x + 1] + rowSum
                integralSq[iRow + x + 1] = integralSq[prevRow + x + 1] + rowSqSum
            }
        }

        // Compact window (~14..24px radius) so individual character loops stay cleanly separated
        val rad = max(7, min(w, h) / 96).coerceAtMost(24)
        for (y in 0 until h) {
            val y1 = max(0, y - rad)
            val y2 = min(h - 1, y + rad)
            val pRow = y * w
            for (x in 0 until w) {
                val x1 = max(0, x - rad)
                val x2 = min(w - 1, x + rad)
                val area = ((x2 - x1 + 1) * (y2 - y1 + 1)).toFloat()
                val sum = integral[(y2 + 1) * iw + (x2 + 1)] -
                    integral[y1 * iw + (x2 + 1)] -
                    integral[(y2 + 1) * iw + x1] +
                    integral[y1 * iw + x1]
                val sqSum = integralSq[(y2 + 1) * iw + (x2 + 1)] -
                    integralSq[y1 * iw + (x2 + 1)] -
                    integralSq[(y2 + 1) * iw + x1] +
                    integralSq[y1 * iw + x1]

                val localMean = sum / area
                val variance = ((sqSum / area) - localMean * localMean).coerceAtLeast(0f)
                val stdDev = kotlin.math.sqrt(variance)
                val v = luma[pRow + x].toFloat()

                val out = when {
                    // Blank low-variance bright paper margin -> pure white (zero pepper noise)
                    localMean >= (218f + thresholdShift * 0.45f).coerceIn(155f, 245f) &&
                        stdDev < 18f &&
                        v >= (165f + thresholdShift * 0.55f).coerceIn(105f, 225f) -> 255
                    // Solid uniform dark banner/logo -> keep solid black (no hollow center)
                    localMean < (78f + thresholdShift * 0.35f).coerceIn(35f, 130f) &&
                        stdDev < 24f &&
                        v < (95f + thresholdShift * 0.35f).coerceIn(50f, 155f) -> blackLevel
                    else -> {
                        // Classic Sauvola threshold: preserves inner white holes inside 'e','a','o' & accents
                        val rawSauvola = localMean * (1f + kSauvola * (stdDev / 128f - 1f))
                        val sauvola = (rawSauvola + thresholdShift).coerceIn(35f, 228f)
                        when {
                            v >= sauvola + 7f -> 255
                            v <= sauvola - 7f -> blackLevel
                            else -> {
                                val t = (v - (sauvola - 7f)) / 14f
                                (blackLevel + t * (255 - blackLevel)).roundToInt().coerceIn(blackLevel, 255)
                            }
                        }
                    }
                }
                pixels[pRow + x] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
            }
        }
    }

    fun applyWatermark(source: Bitmap, text: String, alpha: Float = 0.22f): Bitmap {
        if (text.isBlank()) return source
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 255).roundToInt().coerceIn(20, 180), 0, 105, 92)
            textSize = min(output.width, output.height) * 0.065f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(-32f, output.width / 2f, output.height / 2f)
        val stepX = output.width * 0.72f
        val stepY = output.height * 0.28f
        var y = -output.height * 0.5f
        while (y < output.height * 1.6f) {
            var x = -output.width * 0.5f
            while (x < output.width * 1.6f) {
                canvas.drawText(text, x, y, paint)
                x += stepX
            }
            y += stepY
        }
        canvas.restore()
        return output
    }

    fun stampSignature(
        page: Bitmap,
        signature: Bitmap,
        centerXRatio: Float,
        centerYRatio: Float,
        widthRatio: Float
    ): Bitmap {
        val output = page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val sigW = (output.width * widthRatio.coerceIn(0.15f, 0.75f))
        val aspect = signature.height.toFloat() / max(1, signature.width).toFloat()
        val sigH = sigW * aspect
        val left = output.width * centerXRatio - sigW / 2f
        val top = output.height * centerYRatio - sigH / 2f
        val rect = RectF(left, top, left + sigW, top + sigH)
        canvas.drawBitmap(signature, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return output
    }

    /**
     * Combines front & back ID card (CCCD / CMND / GPLX) bitmaps onto a crisp A4 portrait sheet.
     */
    fun combineIdCardsOnA4(front: Bitmap, back: Bitmap): Bitmap {
        val a4Width = 1240
        val a4Height = 1754
        val result = Bitmap.createBitmap(a4Width, a4Height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(210, 220, 220)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 120)
            textSize = 26f
            textAlign = Paint.Align.CENTER
        }

        val maxCardW = a4Width * 0.68f
        val maxCardH = a4Height * 0.30f

        fun drawCard(bmp: Bitmap, centerY: Float, label: String) {
            val scale = min(maxCardW / bmp.width, maxCardH / bmp.height)
            val w = bmp.width * scale
            val h = bmp.height * scale
            val left = (a4Width - w) / 2f
            val top = centerY - h / 2f
            val dst = RectF(left, top, left + w, top + h)
            canvas.drawBitmap(bmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRect(dst, borderPaint)
            canvas.drawText(label, a4Width / 2f, top + h + 40f, labelPaint)
        }

        drawCard(front, a4Height * 0.31f, "Mặt trước")
        drawCard(back, a4Height * 0.69f, "Mặt sau")

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(170, 185, 185)
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Bản quét bằng BHT SCANNER", a4Width / 2f, a4Height - 48f, footerPaint)
        return result
    }

    fun saveBitmapJpeg(bitmap: Bitmap, dest: File, quality: Int = 90): File {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        return dest
    }
}
