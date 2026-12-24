package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomIconRulesTest {
    @Test fun centerSquare_landscapeAndPortrait() {
        assertEquals(CustomIconRules.CenterSquare(384, 192, 96, 0), CustomIconRules.centerSquare(4000, 2000))
        assertEquals(CustomIconRules.CenterSquare(192, 256, 0, 32), CustomIconRules.centerSquare(3000, 4000))
    }

    @Test fun centerSquare_smallImageIsScaledUp() {
        assertEquals(CustomIconRules.CenterSquare(192, 192, 0, 0), CustomIconRules.centerSquare(10, 10))
    }

    @Test fun centerSquare_extremeAspectIsBounded_andStaysInside() {
        val c = CustomIconRules.centerSquare(100_000, 1)!!
        assertEquals(4096, c.width)
        assertTrue(c.left + CustomIconRules.SIZE_PX <= c.width)
    }

    @Test fun centerSquare_invalidSize() {
        assertNull(CustomIconRules.centerSquare(0, 100))
    }

    @Test fun packageNames() {
        assertTrue(CustomIconRules.isValidPackage("com.example.app_1"))
        listOf("", "..", "../a", "a/b", "a..b", ".a", "a.").forEach { assertFalse(it, CustomIconRules.isValidPackage(it)) }
    }

    @Test fun effectiveShape_perIconChoiceWins_exceptDots() {
        assertEquals(IconShape.CIRCLE, CustomIconRules.effectiveShape(IconShape.DEFAULT, CustomIconShape.ROUND))
        assertEquals(IconShape.DEFAULT, CustomIconRules.effectiveShape(IconShape.CIRCLE, CustomIconShape.SQUARE))
        assertEquals(IconShape.ROUNDED_SQUARE, CustomIconRules.effectiveShape(IconShape.ROUNDED_SQUARE, null))
        assertEquals(IconShape.DOTS, CustomIconRules.effectiveShape(IconShape.DOTS, CustomIconShape.ROUND))
    }
}
