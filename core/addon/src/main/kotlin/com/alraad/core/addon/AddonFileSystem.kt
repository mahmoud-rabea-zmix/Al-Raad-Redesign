package com.alraad.core.addon

import java.io.File

/** The small file surface the installer needs, so its swap logic is testable off-device. */
interface AddonFileSystem {
    fun pathFor(name: String): String

    fun exists(path: String): Boolean

    fun write(
        path: String,
        bytes: ByteArray,
    )

    fun read(path: String): ByteArray?

    fun move(
        from: String,
        to: String,
    )

    fun delete(path: String)
}

/** Real files under the app's own directory. */
class RealAddonFileSystem(
    private val root: File,
) : AddonFileSystem {
    override fun pathFor(name: String): String = File(root, name).absolutePath

    override fun exists(path: String): Boolean = File(path).exists()

    override fun write(
        path: String,
        bytes: ByteArray,
    ) {
        val file = File(path)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    override fun read(path: String): ByteArray? = File(path).takeIf { it.exists() }?.readBytes()

    override fun move(
        from: String,
        to: String,
    ) {
        val target = File(to)
        target.parentFile?.mkdirs()
        val renamed = File(from).renameTo(target)
        if (!renamed) {
            File(from).copyTo(target, overwrite = true)
            File(from).delete()
        }
    }

    override fun delete(path: String) {
        File(path).delete()
    }
}
