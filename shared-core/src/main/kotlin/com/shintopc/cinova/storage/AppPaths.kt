package com.shintopc.cinova.storage

import java.io.File

/**
 * Platform-independent application storage directories with validation and safe resolution.
 */
data class AppPaths(
    val dataDir: File,
    val cacheDir: File,
    val roamingDir: File? = null,
) {
    init {
        validateDir("dataDir", dataDir)
        validateDir("cacheDir", cacheDir)
        roamingDir?.let { validateDir("roamingDir", it) }
    }

    /** Ensures all configured directories exist on disk. */
    fun ensureDirectories(): AppPaths {
        ensureDir("dataDir", dataDir)
        ensureDir("cacheDir", cacheDir)
        roamingDir?.let { ensureDir("roamingDir", it) }
        return this
    }

    /** Resolves a file inside [dataDir], rejecting blank or escaping paths. */
    fun dataFile(relativePath: String): File = resolveInside(dataDir, relativePath)

    /** Resolves a file inside [cacheDir], rejecting blank or escaping paths. */
    fun cacheFile(relativePath: String): File = resolveInside(cacheDir, relativePath)

    private fun validateDir(name: String, dir: File) {
        require(dir.path.isNotBlank()) { "$name must not be blank" }
        require(!dir.exists() || dir.isDirectory) { "$name exists and is not a directory: ${dir.path}" }
    }

    private fun ensureDir(name: String, dir: File) {
        validateDir(name, dir)
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IllegalStateException("Failed to create $name directory: ${dir.path}")
        }
    }

    private fun resolveInside(root: File, relativePath: String): File {
        require(relativePath.isNotBlank()) { "Relative path must not be blank" }
        val rootPath = root.toPath().toAbsolutePath().normalize()
        val targetPath = rootPath.resolve(relativePath).normalize()
        require(targetPath.startsWith(rootPath) && targetPath != rootPath) {
            "Path escapes root directory: $relativePath"
        }
        return targetPath.toFile()
    }
}
