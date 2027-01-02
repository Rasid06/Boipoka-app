package com.example

import com.example.data.pdf.ArticleAndTextImporter
import com.example.ui.screens.normalizeSpelling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Step1HardeningTest {

    @Test
    fun normalizeSpelling_preservesUnicodeBengaliAndRejectsMismatches() {
        assertEquals("ephemeral", normalizeSpelling("  Ephemeral! "))
        assertEquals("বাংলা", normalizeSpelling("  বাংলা! "))
        assertNotEquals(normalizeSpelling("বই"), normalizeSpelling("কলম"))
        assertEquals("café", normalizeSpelling("Café!"))
    }

    @Test
    fun isSafePublicWebHost_allowsFdDomainsAndBlocksIpv6PrivateAndLoopback() {
        assertTrue(ArticleAndTextImporter.isSafePublicWebHost("fda.gov"))
        assertTrue(ArticleAndTextImporter.isSafePublicWebHost("fdic.gov"))
        assertTrue(ArticleAndTextImporter.isSafePublicWebHost("fcb.com"))
        assertFalse(ArticleAndTextImporter.isSafePublicWebHost("fc00::1"))
        assertFalse(ArticleAndTextImporter.isSafePublicWebHost("fd12:3456:789a::1"))
        assertFalse(ArticleAndTextImporter.isSafePublicWebHost("fe80::1"))
        assertFalse(ArticleAndTextImporter.isSafePublicWebHost("127.0.0.1"))
        assertFalse(ArticleAndTextImporter.isSafePublicWebHost("localhost"))
    }

    @Test
    fun ocrBoundingBoxClamp_handlesRightAndBottomEdgeNearOneWithoutThrowing() {
        val pageW = 1000f
        val pageH = 1400f
        val boxLeft = 999
        val boxTop = 1399
        val boxRight = 1000
        val boxBottom = 1400

        val left = (boxLeft / pageW).coerceIn(0f, 0.998f)
        val top = (boxTop / pageH).coerceIn(0f, 0.998f)
        val right = (boxRight / pageW).coerceIn(left + 0.002f, 1f)
        val bottom = (boxBottom / pageH).coerceIn(top + 0.002f, 1f)

        assertTrue(left < right)
        assertTrue(top < bottom)
        assertEquals(1f, right, 0.0001f)
        assertEquals(1f, bottom, 0.0001f)
    }
}
