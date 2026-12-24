package com.bht.scanner

import com.bht.scanner.util.AiScanAssistant
import com.bht.scanner.util.ImageProcessor
import com.bht.scanner.util.ImageProcessor.NormPt
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class DocumentDetectionTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun pointInQuad(px: Float, py: Float, quad: List<NormPt>): Boolean {
        for (i in 0 until 4) {
            val a = quad[i]
            val b = quad[(i + 1) % 4]
            val cross = (b.x - a.x) * (py - a.y) - (b.y - a.y) * (px - a.x)
            if (cross < 0f) return false
        }
        return true
    }

    private fun assertQuadMatches(
        expected: List<NormPt>,
        actual: List<NormPt>,
        maxErr: Float = 0.055f,
        caseName: String
    ) {
        expected.forEachIndexed { i, exp ->
            val act = actual[i]
            val d = hypot(exp.x - act.x, exp.y - act.y)
            assertTrue(
                "$caseName corner $i expected=(${exp.x},${exp.y}) actual=(${act.x},${act.y}) dist=$d",
                d <= maxErr
            )
        }
    }

    @Test
    fun detectsTiltedWhitePaperOnWoodenDeskWithGlareCornerSpot() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        val expected = listOf(
            NormPt(0.18f, 0.14f),
            NormPt(0.86f, 0.19f),
            NormPt(0.80f, 0.87f),
            NormPt(0.12f, 0.82f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                // Wood grain desk
                val wood = 95 + ((y * 3 + x) % 18)
                var color = rgb(wood + 25, wood, wood - 25)

                // Bright glare spot in top-left corner of desk (should be ignored!)
                if (nx < 0.09f && ny < 0.09f) {
                    color = rgb(245, 245, 245)
                }

                // White paper with dark text lines inside
                if (pointInQuad(nx, ny, expected)) {
                    val isText = (y % 18 in 4..7) && nx in 0.25f..0.75f
                    color = if (isText) rgb(35, 35, 35) else rgb(246, 246, 242)
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true, got ${result.sourceLabel}", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.055f, caseName = "TiltedWhiteOnWood")
    }

    @Test
    fun detectsColoredIdCardOnLightDesk() {
        val w = 300
        val h = 220
        val pixels = IntArray(w * h)
        val expected = listOf(
            NormPt(0.16f, 0.22f),
            NormPt(0.84f, 0.20f),
            NormPt(0.85f, 0.78f),
            NormPt(0.15f, 0.80f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                // Light beige/white table
                var color = rgb(232, 228, 220)
                if (pointInQuad(nx, ny, expected)) {
                    // Rounded CCCD-like teal/blue card
                    color = rgb(140, 195, 210)
                    if (nx in 0.22f..0.38f && ny in 0.35f..0.68f) {
                        color = rgb(40, 85, 130) // ID photo block
                    }
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true for ID card", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.055f, caseName = "IdCardOnLightDesk")
    }

    @Test
    fun detectsWhitePaperWithShadowEdgeOnWhiteDesk() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        val expected = listOf(
            NormPt(0.14f, 0.12f),
            NormPt(0.86f, 0.12f),
            NormPt(0.86f, 0.88f),
            NormPt(0.14f, 0.88f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                // Almost identical white desk & white paper, only a 4px soft shadow border around paper
                var color = rgb(236, 236, 234)
                val nearEdge = (abs(nx - 0.14f) < 0.015f || abs(nx - 0.86f) < 0.015f) && ny in 0.12f..0.88f ||
                    (abs(ny - 0.12f) < 0.015f || abs(ny - 0.88f) < 0.015f) && nx in 0.14f..0.86f
                if (nearEdge) {
                    color = rgb(165, 165, 162)
                } else if (pointInQuad(nx, ny, expected)) {
                    val isText = (y % 20 in 5..8) && nx in 0.24f..0.76f
                    color = if (isText) rgb(40, 40, 40) else rgb(248, 248, 248)
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true for white-on-white paper", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.06f, caseName = "WhiteOnWhiteShadow")
    }

    @Test
    fun detectsHeavilyRotatedDocumentUnderUnevenLighting() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        // Rotated ~22 deg clockwise quad
        val expected = listOf(
            NormPt(0.32f, 0.14f),
            NormPt(0.86f, 0.30f),
            NormPt(0.68f, 0.88f),
            NormPt(0.14f, 0.72f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                // Uneven warm desk lighting (left bright, right dark)
                val shade = (130 - nx * 65).toInt()
                var color = rgb(shade + 20, shade, shade - 25)
                if (pointInQuad(nx, ny, expected)) {
                    val paperShade = (242 - nx * 28).toInt()
                    val isText = (y % 14 in 3..5) && nx in 0.32f..0.70f && ny in 0.28f..0.76f
                    color = if (isText) rgb(30, 30, 30) else rgb(paperShade, paperShade, paperShade - 4)
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true for rotated uneven-light page", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.055f, caseName = "RotatedUnevenLight")
    }

    @Test
    fun scanFilterWhitensShadowedPaperWhileKeepingSharpDarkInk() {
        val w = 120
        val h = 120
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                // Left side bright paper (225), right side heavy hand shadow (125)
                val paperBg = if (x < w / 2) 225 else 125
                val isInk = (x in 25..35 || x in 85..95) && (y in 40..80)
                val c = if (isInk) 42 else paperBg
                pixels[y * w + x] = rgb(c, c - 4, c - 8)
            }
        }

        ImageProcessor.enhanceDocumentScanPixels(
            pixels = pixels,
            w = w,
            h = h,
            saturation = 1.24f,
            sharpenAmount = 0.85f,
            whiteSnap = 0.83f,
            inkBoost = 1.32f
        )

        // Shadowed right-side paper pixel should become clean bright white (> 235)
        val shadowedPaperPixel = pixels[60 * w + 105]
        val pr = (shadowedPaperPixel shr 16) and 0xFF
        val pg = (shadowedPaperPixel shr 8) and 0xFF
        val pb = shadowedPaperPixel and 0xFF
        assertTrue("Expected shadowed paper whitened, got ($pr,$pg,$pb)", pr > 235 && pg > 235 && pb > 235)

        // Ink on right side should remain distinctly dark (< 115)
        val inkPixel = pixels[60 * w + 90]
        val ir = (inkPixel shr 16) and 0xFF
        assertTrue("Expected dark ink preserved on shadowed side, got $ir", ir < 115)
    }

    @Test
    fun adaptiveBwKeepsTextCrispUnderHeavyShadow() {
        val w = 120
        val h = 120
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val bg = if (x < w / 2) 230 else 110
                val isText = (x in 86..90) && (y in 35..85)
                val v = if (isText) 45 else bg
                pixels[y * w + x] = rgb(v, v, v)
            }
        }

        ImageProcessor.applyAdaptiveBwPixels(pixels, w, h)

        val bgRight = pixels[60 * w + 105] and 0xFF
        val textRight = pixels[60 * w + 88] and 0xFF
        assertTrue("Expected shadowed background pure white, got $bgRight", bgRight >= 245)
        assertTrue("Expected shadowed text crisp black, got $textRight", textRight <= 25)
    }

    @Test
    fun detectsWhitePaperWithBoldTableLinesInsideAndTouchingBottomMargin() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        // Paper touches near bottom & has subtle border on white-ish table
        val expected = listOf(
            NormPt(0.10f, 0.09f),
            NormPt(0.90f, 0.09f),
            NormPt(0.90f, 0.96f),
            NormPt(0.10f, 0.96f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                // Light cream desk (only slight contrast from white paper + thin edge shadow)
                var color = rgb(210, 206, 198)
                val nearEdge = (abs(nx - 0.10f) < 0.015f || abs(nx - 0.90f) < 0.015f) && ny in 0.09f..0.96f ||
                    (abs(ny - 0.09f) < 0.015f || abs(ny - 0.96f) < 0.015f) && nx in 0.10f..0.90f
                if (nearEdge) {
                    color = rgb(140, 138, 135)
                } else if (pointInQuad(nx, ny, expected)) {
                    // Bold black table grid inside paper (must NOT fool edge detector!)
                    val isTableBorder = (abs(ny - 0.25f) < 0.01f || abs(ny - 0.78f) < 0.01f ||
                        abs(nx - 0.22f) < 0.01f || abs(nx - 0.78f) < 0.01f) &&
                        nx in 0.22f..0.78f && ny in 0.25f..0.78f
                    color = if (isTableBorder) rgb(20, 20, 20) else rgb(248, 248, 248)
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true with inner black table", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.06f, caseName = "BoldInnerTable")
    }

    @Test
    fun detectsPaperSplitByHugeDarkBannerInMiddle() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        val expected = listOf(
            NormPt(0.14f, 0.11f),
            NormPt(0.86f, 0.11f),
            NormPt(0.86f, 0.89f),
            NormPt(0.14f, 0.89f)
        )

        for (y in 0 until h) {
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val ny = y.toFloat() / h
                var color = rgb(90, 70, 55) // Dark desk
                if (pointInQuad(nx, ny, expected)) {
                    // Huge dark chart/banner inside the paper spanning 75% across middle
                    val isDarkChart = nx in 0.20f..0.80f && ny in 0.40f..0.58f
                    color = if (isDarkChart) rgb(32, 36, 40) else rgb(247, 247, 245)
                }
                pixels[y * w + x] = color
            }
        }

        val result = ImageProcessor.detectQuadFromArgbPixels(pixels, w, h)
        assertTrue("Expected detected=true despite dark middle banner", result.detected)
        assertQuadMatches(expected, result.corners, maxErr = 0.055f, caseName = "DarkBannerInside")
    }

    @Test
    fun dynamicAiRankingPrefersLatestStrongestFutureModels() {
        val geminiCandidates = listOf(
            "gemini-2.0-flash",
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-3.0-flash",
            "gemini-3.5-pro-preview"
        )
        val rankedGemini = geminiCandidates.sortedByDescending { AiScanAssistant.scoreGeminiModelId(it) }
        assertTrue(
            "Expected future gemini-3.5-pro-preview first, got $rankedGemini",
            rankedGemini.first() == "gemini-3.5-pro-preview"
        )
        assertTrue(
            "Expected gemini-2.5-pro > gemini-2.5-flash",
            rankedGemini.indexOf("gemini-2.5-pro") < rankedGemini.indexOf("gemini-2.5-flash")
        )

        val openAiCandidates = listOf(
            "gpt-4o-mini",
            "gpt-4o",
            "gpt-4.1",
            "gpt-5-mini",
            "gpt-5.2",
            "gpt-6-pro"
        )
        val rankedOpenAi = openAiCandidates.sortedByDescending { AiScanAssistant.scoreOpenAiModelId(it) }
        assertTrue(
            "Expected future gpt-6-pro first, got $rankedOpenAi",
            rankedOpenAi.first() == "gpt-6-pro"
        )
        assertTrue(
            "Expected gpt-5.2 > gpt-4.1 > gpt-4o > gpt-4o-mini",
            rankedOpenAi.indexOf("gpt-5.2") < rankedOpenAi.indexOf("gpt-4.1") &&
                rankedOpenAi.indexOf("gpt-4.1") < rankedOpenAi.indexOf("gpt-4o") &&
                rankedOpenAi.indexOf("gpt-4o") < rankedOpenAi.indexOf("gpt-4o-mini")
        )
    }

    @Test
    fun detectsCurvedWaveArchOnBookPageAndFlattensDirection() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)
        // Arched book-page text lines bowing downward by +8px in the middle
        for (y in 0 until h) {
            for (x in 0 until w) {
                val u = (x - w / 2f) / (w / 2f) // -1..1
                val archOffset = ((1f - u * u) * 8f).toInt()
                val localY = y - archOffset
                val isLine = (localY in 40..280) && (localY % 24 in 0..3) && (x in 24..216)
                pixels[y * w + x] = if (isLine) rgb(25, 25, 25) else rgb(250, 250, 250)
            }
        }

        val shifts = ImageProcessor.estimateColumnWaveShifts(pixels, w, h, cols = 16)
        assertTrue("Expected non-null wave curvature shifts", shifts != null)
        // Center column counter-shift should pull downward bow UP (negative shift) or opposite of edges
        val midShift = shifts!![8]
        val edgeShift = shifts[0]
        assertTrue(
            "Expected significant counter-wave at center vs edges (mid=$midShift, edge=$edgeShift)",
            abs(midShift - edgeShift) * h >= 3.0f
        )
    }

    @Test
    fun adaptiveBwKeepsSolidBoldHeaderBlackAndBlankMarginPureWhite() {
        val w = 140
        val h = 140
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val inSolidBox = x in 30..90 && y in 30..65
                // Slight JPEG noise in blank margin (215..235), dark solid header box (40)
                val bgNoise = if ((x + y) % 5 == 0) 216 else 234
                pixels[y * w + x] = if (inSolidBox) rgb(40, 40, 40) else rgb(bgNoise, bgNoise, bgNoise)
            }
        }

        ImageProcessor.applyAdaptiveBwPixels(pixels, w, h)
        val centerOfSolidBox = pixels[48 * w + 60] and 0xFF
        val marginPixel = pixels[15 * w + 15] and 0xFF
        assertTrue("Solid black header center must stay crisp black, got $centerOfSolidBox", centerOfSolidBox <= 20)
        assertTrue("Blank margin with light noise must stay pure white, got $marginPixel", marginPixel == 255)
    }

    @Test
    fun sauvolaBwKeepsInnerLetterHoleOpenAndClean() {
        val w = 160
        val h = 160
        val pixels = IntArray(w * h)
        val cx = 80
        val cy = 80
        // Simulate a dense circular ring letter like 'o'/'e' (outer radius 16, inner hole radius 6)
        // on slightly shaded off-white paper (195..205) so Sauvola must NOT clog the inner hole black.
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (x - cx).toFloat()
                val dy = (y - cy).toFloat()
                val distSq = dx * dx + dy * dy
                val isInkRing = distSq in 36f..256f // radius 6..16 (10px ring surrounding a 12px white hole)
                pixels[y * w + x] = if (isInkRing) rgb(42, 42, 42) else rgb(202, 202, 202)
            }
        }

        ImageProcessor.normalizeIlluminationOnlyPixels(pixels, w, h)
        ImageProcessor.applyAdaptiveBwPixels(pixels, w, h)

        val innerHoleLuma = pixels[cy * w + cx] and 0xFF
        val ringStrokeLuma = pixels[cy * w + (cx + 11)] and 0xFF
        val paperMarginLuma = pixels[12 * w + 12] and 0xFF

        assertTrue("Inner letter loop hole must stay open WHITE (255), got $innerHoleLuma", innerHoleLuma == 255)
        assertTrue("Letter stroke must remain crisp black (<= 20), got $ringStrokeLuma", ringStrokeLuma <= 20)
        assertTrue("Blank paper margin must stay pure WHITE (255), got $paperMarginLuma", paperMarginLuma == 255)
    }

    @Test
    fun removeLightWatermarkClearsLightDraftAndKeepsDarkText() {
        val w = 140
        val h = 140
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val isDarkText = y in 65..74 && x in 20..120
                val isLightWatermark = y in 25..45 && x in 30..110
                pixels[y * w + x] = when {
                    isDarkText -> rgb(28, 28, 28)
                    isLightWatermark -> rgb(188, 192, 196) // typical light gray "DRAFT" watermark
                    else -> rgb(246, 246, 246)
                }
            }
        }

        ImageProcessor.removeLightWatermarkPixels(pixels, w, h)

        val watermarkPixel = pixels[35 * w + 70] and 0xFF
        val textPixel = pixels[70 * w + 70] and 0xFF
        assertTrue("Light gray watermark should be cleared to pure white (255), got $watermarkPixel", watermarkPixel == 255)
        assertTrue("Dark document text must stay crisp dark (<= 60), got $textPixel", textPixel <= 60)
    }

    @Test
    fun colorFilterPreservesHighlighterAndStampsWhileWhiteningPaper() {
        val w = 140
        val h = 140
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = when {
                    y in 25..40 && x in 20..110 -> rgb(245, 240, 75)   // Bright yellow highlighter (high luma + high chroma!)
                    y in 60..80 && x in 25..55 -> rgb(215, 55, 55)     // Red official stamp
                    y in 95..110 && x in 25..115 -> rgb(32, 32, 32)    // Crisp dark text
                    x >= w / 2 -> rgb(145, 145, 145)                   // Heavy shadow on right margin
                    else -> rgb(225, 224, 222)
                }
            }
        }

        ImageProcessor.enhanceDocumentScanPixels(
            pixels = pixels,
            w = w,
            h = h,
            saturation = 1.16f,
            sharpenAmount = 0.85f,
            whiteSnap = 0.78f,
            inkBoost = 1.46f,
            vibrance = 0.30f,
            paperWhiteFloor = 255,
            chromaProtect = true
        )

        val hi = pixels[32 * w + 60]
        val hiR = (hi shr 16) and 0xFF
        val hiB = hi and 0xFF
        assertTrue(
            "Yellow highlighter must NOT be bleached white; expected R - B >= 85, got ($hiR, ${((hi shr 8) and 0xFF)}, $hiB)",
            hiR - hiB >= 85
        )

        val stamp = pixels[70 * w + 40]
        val stR = (stamp shr 16) and 0xFF
        val stG = (stamp shr 8) and 0xFF
        assertTrue("Red stamp must stay vivid red (R - G >= 90), got ($stR, $stG)", stR - stG >= 90)

        val shadowMargin = pixels[15 * w + 120] and 0xFF
        assertTrue("Shadowed neutral margin must still become bright white (>= 240), got $shadowMargin", shadowMargin >= 240)
    }

    @Test
    fun customAdjustmentsProduceStrongClearTonalAndColorImpact() {
        val midtone = rgb(110, 125, 160) // blue-tinted ink/photo sample

        val brighter = IntArray(4) { midtone }
        ImageProcessor.applyCustomAdjustmentsPixels(brighter, 2, 2, brightness = 65f)
        val bLuma = (((brighter[0] shr 16) and 0xFF) * 299 + ((brighter[0] shr 8) and 0xFF) * 587 + (brighter[0] and 0xFF) * 114) / 1000

        val darker = IntArray(4) { midtone }
        ImageProcessor.applyCustomAdjustmentsPixels(darker, 2, 2, brightness = -65f)
        val dLuma = (((darker[0] shr 16) and 0xFF) * 299 + ((darker[0] shr 8) and 0xFF) * 587 + (darker[0] and 0xFF) * 114) / 1000

        assertTrue("Brightness +65 vs -65 must create large tonal swing (>= 110 luma diff), got $bLuma vs $dLuma", bLuma - dLuma >= 110)

        val mono = IntArray(4) { rgb(180, 90, 90) }
        ImageProcessor.applyCustomAdjustmentsPixels(mono, 2, 2, saturation = 0f)
        val mr = (mono[0] shr 16) and 0xFF
        val mg = (mono[0] shr 8) and 0xFF
        assertTrue("Saturation 0 must desaturate evenly (|R-G| <= 2), got $mr vs $mg", abs(mr - mg) <= 2)

        val warm = IntArray(4) { rgb(210, 210, 210) }
        ImageProcessor.applyCustomAdjustmentsPixels(warm, 2, 2, warmth = 45f)
        val wr = (warm[0] shr 16) and 0xFF
        val wb = warm[0] and 0xFF
        assertTrue("Warmth +45 must clearly shift paper warmer (R - B >= 35), got $wr vs $wb", wr - wb >= 35)
    }

    @Test
    fun bwBrightnessControlRescuesFaintTextOrCleansBackground() {
        val w = 120
        val h = 120
        val faintStroke = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                // Pale gray handwriting/pencil (155) on 205 paper (diff = 50, slightly tricky on high brightness)
                faintStroke[y * w + x] = if (x in 55..62 && y in 30..90) rgb(155, 155, 155) else rgb(208, 208, 208)
            }
        }

        val darkBias = faintStroke.copyOf()
        // Negative brightness (-65) -> positive thresholdShift (+38f) picks up faint strokes as black
        ImageProcessor.applyAdaptiveBwPixels(darkBias, w, h, kSauvola = 0.24f, thresholdShift = 38f, blackLevel = 10)
        val rescuedPixel = darkBias[60 * w + 58] and 0xFF

        val lightBias = faintStroke.copyOf()
        // Positive brightness (+65) -> negative thresholdShift (-38f) drops pale smudge to pure white
        ImageProcessor.applyAdaptiveBwPixels(lightBias, w, h, kSauvola = 0.24f, thresholdShift = -38f, blackLevel = 10)
        val cleanedPixel = lightBias[60 * w + 58] and 0xFF

        assertTrue("Negative brightness threshold should rescue faint stroke to black (<= 20), got $rescuedPixel", rescuedPixel <= 20)
        assertTrue("Positive brightness threshold should clear faint stroke to white (255), got $cleanedPixel", cleanedPixel == 255)
    }
}
