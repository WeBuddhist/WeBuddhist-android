package org.pecha.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter `responsive_image_test`. */
class ResponsiveImageTest {
    private val image = ResponsiveImage("thumb.webp", "medium.webp", "original.webp")

    @Test
    fun `uses the thumbnail for small targets, medium for mid-size, original for large`() {
        assertEquals("thumb.webp", image.urlForMaxPhysicalPixels(200))
        assertEquals("medium.webp", image.urlForMaxPhysicalPixels(800))
        assertEquals("original.webp", image.urlForMaxPhysicalPixels(2000))
    }

    @Test
    fun `falls back when a size is missing`() {
        val partial = ResponsiveImage(thumbnail = "thumb.webp")
        assertEquals("thumb.webp", partial.urlForMaxPhysicalPixels(2000))
        assertEquals("medium.webp", ResponsiveImage(medium = "medium.webp", original = null).urlForMaxPhysicalPixels(100))
    }

    @Test
    fun `scales the layout by the screen density`() {
        assertEquals("thumb.webp", image.urlForLayout(width = 100f, height = null, density = 3f))
        assertEquals("medium.webp", image.urlForLayout(width = 200f, height = null, density = 3f))
        assertEquals("original.webp", image.urlForLayout(width = 360f, height = 640f, density = 3f))
    }

    @Test
    fun `with no layout size, or no image, picks the smallest or nothing`() {
        assertEquals("thumb.webp", image.urlForLayout(width = Float.POSITIVE_INFINITY, height = null, density = 2f))
        assertNull(ResponsiveImage().urlForMaxPhysicalPixels(500))
        assertTrue(ResponsiveImage(thumbnail = "").isEmpty)
        assertEquals("a", ResponsiveImage.uniform("a").original)
    }
}
