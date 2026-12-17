package com.micaelsan.acabei.ui.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrFromImageTest {
    @Test
    fun prefers_the_pairing_link_among_reads() {
        val raws = listOf(
            "https://outro.site/pagina",
            "acabei://pair?host=192.168.0.10&port=4747&token=abc123",
        )
        assertEquals("acabei://pair?host=192.168.0.10&port=4747&token=abc123", preferredRaw(raws))
    }

    @Test
    fun falls_back_to_the_first_read() {
        assertEquals("https://outro.site/pagina", preferredRaw(listOf("https://outro.site/pagina")))
        assertNull(preferredRaw(emptyList()))
    }

    @Test
    fun grid_tiles_cover_the_photo_with_overlap() {
        val tiles = gridTiles(2000, 1000)
        assertEquals(4, tiles.size)
        assertEquals(Tile(0, 0, 1400, 700), tiles.first())
        assertEquals(Tile(600, 300, 1400, 700), tiles.last())
        assertEquals(1, gridTiles(1, 1).size)
        assertEquals(emptyList<Tile>(), gridTiles(0, 10))
    }

    @Test
    fun scales_big_photos_and_keeps_small_ones() {
        assertEquals(1, sampleSizeFor(1080, 1920))
        assertEquals(1, sampleSizeFor(2048, 1000))
        assertEquals(2, sampleSizeFor(4000, 3000))
        assertEquals(4, sampleSizeFor(6000, 3000))
        assertEquals(1, sampleSizeFor(0, 0))
    }
}
