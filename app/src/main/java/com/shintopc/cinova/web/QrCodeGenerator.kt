/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level L, Versions 1..6).
 * Capacity at Version 6-L is 134 bytes, sufficient for local LAN pairing URLs without
 * adding any external QR dependency to the APK.
 */
object QrCodeGenerator {
    private data class VersionSpec(val version: Int, val size: Int, val totalCodewords: Int, val ecCodewordsPerBlock: Int, val blocks: Int)

    private val VERSIONS = listOf(
        VersionSpec(1, 21, 26, 7, 1),   // 19 data bytes -> max ~17 chars
        VersionSpec(2, 25, 44, 10, 1),  // 34 data bytes -> max ~32 chars
        VersionSpec(3, 29, 70, 15, 1),  // 55 data bytes -> max ~53 chars
        VersionSpec(4, 33, 100, 20, 1), // 80 data bytes -> max ~78 chars
        VersionSpec(5, 37, 134, 26, 1), // 108 data bytes -> max ~106 chars
        VersionSpec(6, 41, 172, 18, 2), // 136 data bytes (2 blocks of 68) -> max ~134 chars
    )

    private val ALIGNMENT_POSITIONS = mapOf(
        1 to emptyList(),
        2 to listOf(6, 18),
        3 to listOf(6, 22),
        4 to listOf(6, 26),
        5 to listOf(6, 30),
        6 to listOf(6, 34),
    )

    // GF(256) with primitive polynomial 0x11D
    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    /** Encodes [text] into a boolean matrix (`true` = dark module) or null if too long. */
    fun encodeMatrix(text: String): Array<BooleanArray>? {
        val dataBytes = text.toByteArray(Charsets.UTF_8)
        val spec = VERSIONS.firstOrNull {
            val dataCodewords = it.totalCodewords - it.ecCodewordsPerBlock * it.blocks
            dataBytes.size + 2 <= dataCodewords
        } ?: return null

        val dataCodewordsCount = spec.totalCodewords - spec.ecCodewordsPerBlock * spec.blocks
        val bits = ArrayList<Int>(dataCodewordsCount * 8)

        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Byte mode indicator (0100) + 8-bit character count (for versions 1..9)
        pushBits(0b0100, 4)
        pushBits(dataBytes.size, 8)
        for (b in dataBytes) {
            pushBits(b.toInt() and 0xFF, 8)
        }
        // Terminator (up to 4 zeros)
        val maxBits = dataCodewordsCount * 8
        val term = minOf(4, maxBits - bits.size)
        pushBits(0, term)
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val dataCodewords = IntArray(dataCodewordsCount)
        var idx = 0
        for (i in 0 until bits.size step 8) {
            var v = 0
            for (j in 0 until 8) v = (v shl 1) or bits[i + j]
            dataCodewords[idx++] = v
        }
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (idx < dataCodewordsCount) {
            dataCodewords[idx++] = padBytes[padIdx % 2]
            padIdx++
        }

        // Split into blocks and compute Reed-Solomon EC codewords
        val blockSize = dataCodewordsCount / spec.blocks
        val dataBlocks = Array(spec.blocks) { b ->
            dataCodewords.copyOfRange(b * blockSize, (b + 1) * blockSize)
        }
        val ecBlocks = Array(spec.blocks) { b ->
            reedSolomon(dataBlocks[b], spec.ecCodewordsPerBlock)
        }

        val finalCodewords = ArrayList<Int>(spec.totalCodewords)
        for (i in 0 until blockSize) {
            for (b in 0 until spec.blocks) finalCodewords.add(dataBlocks[b][i])
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (b in 0 until spec.blocks) finalCodewords.add(ecBlocks[b][i])
        }

        // Build matrix
        val n = spec.size
        val modules = Array(n) { BooleanArray(n) }
        val reserved = Array(n) { BooleanArray(n) }

        fun setModule(r: Int, c: Int, dark: Boolean, lock: Boolean = true) {
            if (r in 0 until n && c in 0 until n) {
                modules[r][c] = dark
                if (lock) reserved[r][c] = true
            }
        }

        fun drawFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r !in 0 until n || c !in 0 until n) continue
                    val dark = dr in 0..6 && dc in 0..6 &&
                        (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr in 2..4 && dc in 2..4))
                    setModule(r, c, dark)
                }
            }
        }

        fun drawAlignment(centerR: Int, centerC: Int) {
            for (dr in -2..2) {
                for (dc in -2..2) {
                    val dark = dr == -2 || dr == 2 || dc == -2 || dc == 2 || (dr == 0 && dc == 0)
                    setModule(centerR + dr, centerC + dc, dark)
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        val alignPos = ALIGNMENT_POSITIONS[spec.version].orEmpty()
        for (r in alignPos) {
            for (c in alignPos) {
                if (reserved[r][c]) continue
                drawAlignment(r, c)
            }
        }

        // Timing patterns
        for (i in 8 until n - 8) {
            val dark = i % 2 == 0
            if (!reserved[6][i]) setModule(6, i, dark)
            if (!reserved[i][6]) setModule(i, 6, dark)
        }

        // Dark module
        setModule(n - 8, 8, true)

        // Reserve format info areas
        for (i in 0..8) {
            if (i != 6) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0..7) {
            reserved[8][n - 1 - i] = true
            reserved[n - 1 - i][8] = true
        }

        // Place data bits (zigzag upward/downward)
        val totalBits = ArrayList<Int>(finalCodewords.size * 8 + 7)
        for (cw in finalCodewords) {
            for (b in 7 downTo 0) totalBits.add((cw ushr b) and 1)
        }
        var bitIdx = 0
        var up = true
        var col = n - 1
        while (col > 0) {
            if (col == 6) col--
            val rows = if (up) (n - 1 downTo 0) else (0 until n)
            for (r in rows) {
                for (dc in 0..1) {
                    val c = col - dc
                    if (!reserved[r][c]) {
                        val bit = if (bitIdx < totalBits.size) totalBits[bitIdx++] else 0
                        modules[r][c] = bit == 1
                    }
                }
            }
            up = !up
            col -= 2
        }

        // Apply Mask 0 ((r + c) % 2 == 0) + Format Info for ECC L (01) + Mask 0 (000) -> 01000
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (!reserved[r][c] && (r + c) % 2 == 0) {
                    modules[r][c] = !modules[r][c]
                }
            }
        }
        val formatBits = formatInfoBits(eccLevel = 0b01, mask = 0)
        for (i in 0..5) {
            modules[8][i] = ((formatBits ushr (14 - i)) and 1) == 1
            modules[n - 1 - i][8] = ((formatBits ushr i) and 1) == 1
        }
        modules[8][7] = ((formatBits ushr 8) and 1) == 1
        modules[8][8] = ((formatBits ushr 7) and 1) == 1
        modules[7][8] = ((formatBits ushr 6) and 1) == 1
        for (i in 0..6) {
            modules[6 - i][8] = ((formatBits ushr (5 - i + 1)) and 1) == 1
        }
        // Fix exact bit positions for format info around top-left and right/bottom
        writeFormatInfo(modules, n, formatBits)
        return modules
    }

    private fun writeFormatInfo(modules: Array<BooleanArray>, n: Int, fmt: Int) {
        fun bit(pos: Int) = ((fmt ushr pos) and 1) == 1
        // Horizontal: (8,0..5), (8,7), (8,8), (8,n-8..n-1)
        for (i in 0..5) modules[8][i] = bit(14 - i)
        modules[8][7] = bit(8)
        modules[8][8] = bit(7)
        for (i in 0..7) modules[8][n - 8 + i] = bit(7 - i)
        // Vertical: (n-1..n-7, 8), (7,8), (5..0,8)
        for (i in 0..6) modules[n - 1 - i][8] = bit(14 - i)
        modules[7][8] = bit(6)
        for (i in 0..5) modules[5 - i][8] = bit(5 - i)
    }

    private fun formatInfoBits(eccLevel: Int, mask: Int): Int {
        val data = (eccLevel shl 3) or mask
        var d = data shl 10
        val gen = 0b10100110111
        for (i in 14 downTo 10) {
            if (((d ushr i) and 1) != 0) {
                d = d xor (gen shl (i - 10))
            }
        }
        return ((data shl 10) or d) xor 0b101010000010010
    }

    private fun reedSolomon(data: IntArray, ecCount: Int): IntArray {
        val gen = generatorPoly(ecCount)
        val res = IntArray(data.size + ecCount)
        System.arraycopy(data, 0, res, 0, data.size)
        for (i in data.indices) {
            val coef = res[i]
            if (coef != 0) {
                for (j in 1 until gen.size) {
                    res[i + j] = res[i + j] xor gfMul(gen[j], coef)
                }
            }
        }
        return res.copyOfRange(data.size, res.size)
    }

    private fun generatorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            poly = polyMul(poly, intArrayOf(1, GF_EXP[i]))
        }
        return poly
    }

    private fun polyMul(a: IntArray, b: IntArray): IntArray {
        val res = IntArray(a.size + b.size - 1)
        for (i in a.indices) {
            for (j in b.indices) {
                res[i + j] = res[i + j] xor gfMul(a[i], b[j])
            }
        }
        return res
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

    /** Renders [text] as a crisp square [Bitmap] with a 2-module quiet zone. */
    fun toBitmap(text: String, pixelSize: Int = 512): Bitmap? {
        val matrix = encodeMatrix(text) ?: return null
        val n = matrix.size
        val quiet = 2
        val total = n + quiet * 2
        val scale = (pixelSize / total).coerceAtLeast(4)
        val dim = total * scale
        val pixels = IntArray(dim * dim) { AndroidColor.WHITE }
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (matrix[r][c]) {
                    val startY = (r + quiet) * scale
                    val startX = (c + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (startY + dy) * dim + startX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = AndroidColor.BLACK
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, dim, dim, Bitmap.Config.ARGB_8888)
    }
}
