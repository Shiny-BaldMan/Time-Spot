package com.timespot.app

import java.io.File

/** Trial-mode capsule photos, kept in app-private storage as `root/{capsuleKey}/{i}.jpg`. */
class LocalPhotoStore(private val root: File) {
    fun save(capsuleKey: String, photos: List<ByteArray>): List<String> {
        if (photos.isEmpty()) return emptyList()
        val dir = File(root, capsuleKey).apply { mkdirs() }
        return photos.mapIndexed { index, bytes ->
            File(dir, "$index.jpg").apply { writeBytes(bytes) }.absolutePath
        }
    }

    fun load(path: String): ByteArray = File(path).readBytes()

    fun delete(paths: List<String>) {
        val dirs = paths.mapNotNull { File(it).also { file -> file.delete() }.parentFile }.toSet()
        dirs.filter { it.parentFile == root && it.list().isNullOrEmpty() }.forEach { it.delete() }
    }
}
