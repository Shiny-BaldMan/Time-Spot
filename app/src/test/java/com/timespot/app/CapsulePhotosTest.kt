package com.timespot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CapsulePhotosTest {
    @Test fun scaledSize_landscapeLarge() = assertEquals(1600 to 1200, CapsulePhotos.scaledSize(4000, 3000))
    @Test fun scaledSize_portraitLarge() = assertEquals(1200 to 1600, CapsulePhotos.scaledSize(3000, 4000))
    @Test fun scaledSize_smallUnchanged() = assertEquals(800 to 600, CapsulePhotos.scaledSize(800, 600))

    @Test fun sampleSize_keepsAtLeastMaxEdge() {
        assertEquals(2, CapsulePhotos.sampleSizeFor(4000, 3000)) // 2000px >= 1600
        assertEquals(1, CapsulePhotos.sampleSizeFor(1600, 1200))
        assertEquals(4, CapsulePhotos.sampleSizeFor(8000, 6000))
    }

    @Test fun storagePath_format() =
        assertEquals("capsules/u1/c1/4.jpg", CapsulePhotos.storagePath("u1", "c1", 4))

    @Test(expected = IllegalArgumentException::class)
    fun storagePath_rejectsSixth() { CapsulePhotos.storagePath("u1", "c1", 5) }

    @Test fun acceptPicked_trimsToRemaining() =
        assertEquals(listOf("a", "b") to true, CapsulePhotos.acceptPicked(3, listOf("a", "b", "c", "d")))

    @Test fun acceptPicked_fitsAll() =
        assertEquals(listOf("a") to false, CapsulePhotos.acceptPicked(0, listOf("a")))

    @Test fun acceptPicked_full() =
        assertEquals(emptyList<String>() to true, CapsulePhotos.acceptPicked(5, listOf("a")))

    private val p0 = "capsules/u1/c1/0.jpg"
    private val p1 = "capsules/u1/c1/1.jpg"

    @Test fun photoPathsFrom_handlesLegacyAndJunk() {
        assertEquals(emptyList<String>(), CapsulePhotos.photoPathsFrom(null, "u1", "c1"))
        assertEquals(emptyList<String>(), CapsulePhotos.photoPathsFrom("x", "u1", "c1"))
        assertEquals(listOf(p0, p1), CapsulePhotos.photoPathsFrom(listOf(p0, 3, null, p1), "u1", "c1"))
        assertEquals(5, CapsulePhotos.photoPathsFrom(List(7) { "capsules/u1/c1/${it % 5}.jpg" }, "u1", "c1").size)
    }

    @Test fun photoPathsFrom_dropsEmptyAndForeignPaths() {
        // A tampered capsule must not crash the reader (storage child("") throws) or point elsewhere.
        assertEquals(listOf(p0), CapsulePhotos.photoPathsFrom(listOf("", "x", "capsules/u2/c1/0.jpg", "capsules/u1/c9/1.jpg", "capsules/u1/c1/5.jpg", p0), "u1", "c1"))
    }
}
