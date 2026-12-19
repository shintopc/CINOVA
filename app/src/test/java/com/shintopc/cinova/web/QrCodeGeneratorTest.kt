/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeGeneratorTest {

    @Test
    fun encodesLocalPairingUrlIntoValidSquareMatrix() {
        val matrix = QrCodeGenerator.encodeMatrix("http://192.168.1.42:8080/?pair=0123456789abcdef01234567")
        assertNotNull(matrix)
        val n = matrix!!.size
        assertTrue(n >= 21)
        assertEquals(n, matrix[0].size)
        // Top-left finder pattern outer corners must be dark
        assertTrue(matrix[0][0])
        assertTrue(matrix[0][6])
        assertTrue(matrix[6][0])
        assertTrue(matrix[6][6])
    }

    @Test
    fun returnsNullWhenInputExceedsMaxCapacity() {
        val tooLong = "http://192.168.1.1:8080/" + "a".repeat(200)
        assertNull(QrCodeGenerator.encodeMatrix(tooLong))
    }
}
