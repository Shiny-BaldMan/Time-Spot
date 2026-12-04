package com.timespot.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalPhotoStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun save_writesEachPhotoAndLoadsSameBytes() {
        val store = LocalPhotoStore(temp.root)
        val paths = store.save("cap1", listOf(byteArrayOf(1, 2), byteArrayOf(3)))
        assertEquals(2, paths.size)
        assertTrue(paths.all { File(it).isFile })
        assertArrayEquals(byteArrayOf(1, 2), store.load(paths[0]))
        assertArrayEquals(byteArrayOf(3), store.load(paths[1]))
    }

    @Test fun delete_removesFiles() {
        val store = LocalPhotoStore(temp.root)
        val paths = store.save("cap1", listOf(byteArrayOf(1)))
        store.delete(paths)
        assertFalse(File(paths[0]).exists())
    }

    @Test fun save_emptyCreatesNothing() {
        val store = LocalPhotoStore(temp.root)
        assertEquals(emptyList<String>(), store.save("cap1", emptyList()))
        assertFalse(File(temp.root, "cap1").exists())
    }
}
