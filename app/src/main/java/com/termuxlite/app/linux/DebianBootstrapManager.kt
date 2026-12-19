package com.termuxlite.app.linux

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

enum class BootstrapStage {
    IDLE,
    FETCHING_METADATA,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    CONFIGURING,
    COMPLETED,
    FAILED
}

enum class DistroType(
    val key: String,
    val displayName: String,
    val bannerName: String
) {
    DEBIAN_BOOKWORM("debian_bookworm", "Debian 12 (Bookworm)", "Debian ARM64 (PRoot)"),
    KALI_ROLLING("kali_rolling", "Kali Linux (Rootless ARM64)", "Kali Linux ARM64 (PRoot)");

    companion object {
        fun fromKey(key: String?): DistroType =
            entries.firstOrNull { it.key == key } ?: DEBIAN_BOOKWORM
    }
}

data class BootstrapState(
    val stage: BootstrapStage = BootstrapStage.IDLE,
    val progress: Float = 0f,
    val statusMessage: String = "Ready to initialize Linux userspace.",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val distro: DistroType = DistroType.DEBIAN_BOOKWORM
)

class DebianBootstrapManager(
    private val envManager: LinuxEnvironmentManager,
    private val prefs: android.content.SharedPreferences
) {

    private val _selectedDistro = MutableStateFlow(
        DistroType.fromKey(prefs.getString("linux_distro", DistroType.DEBIAN_BOOKWORM.key))
    )
    val selectedDistro: StateFlow<DistroType> = _selectedDistro.asStateFlow()

    private val _state = MutableStateFlow(BootstrapState(distro = _selectedDistro.value, statusMessage = defaultStatus(_selectedDistro.value)))
    val state: StateFlow<BootstrapState> = _state.asStateFlow()

    companion object {
        // Official Linux Containers Debian Bookworm ARM64 rootfs index
        const val BASE_URL = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
        const val META_INDEX_URL = "https://images.linuxcontainers.org/meta/1.0/index-system"
        const val ROOTFS_FILENAME = "rootfs.tar.xz"
        const val SHA256_FILENAME = "SHA256SUMS"

        // Official Kali NetHunter rootfs (minimal ARM64)
        const val KALI_BASE_URL = "https://kali.download/nethunter-images/current/rootfs/"
        const val KALI_ROOTFS_FILENAME = "kali-nethunter-rootfs-minimal-arm64.tar.xz"
        const val KALI_SHA256_URL = "https://kali.download/nethunter-images/current/rootfs/SHA256SUMS"

        private fun defaultStatus(distro: DistroType): String = when (distro) {
            DistroType.DEBIAN_BOOKWORM -> "Ready to initialize Debian 12 (Bookworm) ARM64 userspace."
            DistroType.KALI_ROLLING -> "Ready to initialize Kali Linux (Rootless NetHunter ARM64) userspace."
        }

        fun resolveSafeTarget(rootDir: File, entryName: String): File {
            val cleanName = entryName.removePrefix("./").trimStart('/')
            val rootPath = rootDir.toPath().toAbsolutePath().normalize()
            val targetPath = rootPath.resolve(cleanName).normalize()
            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Blocked Zip-Slip path traversal entry: $entryName")
            }
            return targetPath.toFile()
        }

        internal fun isInsideCanonicalRoot(path: File, canonicalRoot: File): Boolean {
            val rootPath = canonicalRoot.path
            val p = path.path
            return p == rootPath || p.startsWith(rootPath + File.separator)
        }

        internal fun ensurePathInsideRoot(path: File, canonicalRoot: File, entryName: String) {
            val canonical = path.canonicalFile
            if (!isInsideCanonicalRoot(canonical, canonicalRoot)) {
                throw SecurityException("Blocked tar entry escaping rootfs: $entryName -> ${canonical.path}")
            }
        }

        internal fun ensureParentSafe(target: File, canonicalRoot: File, entryName: String) {
            val rootPath = canonicalRoot.path
            var current: File? = target.parentFile
            while (current != null) {
                val currentPath = current.path
                if (currentPath == rootPath) break
                if (!currentPath.startsWith(rootPath + File.separator) && currentPath != rootPath) {
                    throw SecurityException("Blocked tar entry with parent outside rootfs: $entryName")
                }
                if (Files.exists(current.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(current.toPath())) {
                        val resolved = current.canonicalFile
                        if (!isInsideCanonicalRoot(resolved, canonicalRoot)) {
                            throw SecurityException("Blocked tar entry through symlinked parent outside rootfs: $entryName")
                        }
                    }
                    val canonicalCurrent = current.canonicalFile
                    if (!isInsideCanonicalRoot(canonicalCurrent, canonicalRoot)) {
                        throw SecurityException("Blocked tar entry through parent outside rootfs: $entryName")
                    }
                }
                current = current.parentFile
            }
            val canonicalParent = (target.parentFile ?: canonicalRoot).canonicalFile
            if (!isInsideCanonicalRoot(canonicalParent, canonicalRoot)) {
                throw SecurityException("Blocked tar entry with canonical parent outside rootfs: $entryName")
            }
        }

        internal fun normalizeTarEntryName(entryName: String): String {
            var cleanName = entryName.removePrefix("./").trimStart('/')
            if (cleanName.startsWith("kali-arm64/")) {
                cleanName = cleanName.removePrefix("kali-arm64/").trimStart('/')
            }
            return cleanName
        }

        internal fun resolveHardlinkTarget(rootfsDir: File, canonicalRoot: File, entryLinkName: String): File {
            val target = resolveSafeTarget(rootfsDir, normalizeTarEntryName(entryLinkName))
            ensureParentSafe(target, canonicalRoot, entryLinkName)
            ensurePathInsideRoot(target, canonicalRoot, entryLinkName)
            return target
        }

        internal fun isSafeRelativeSymlink(linkTarget: String, targetFile: File, canonicalRoot: File): Boolean {
            return runCatching {
                val parent = targetFile.parentFile ?: return@runCatching false
                val resolved = parent.toPath().resolve(linkTarget).normalize().toFile().canonicalFile
                isInsideCanonicalRoot(resolved, canonicalRoot)
            }.getOrDefault(false)
        }

        internal fun validateTarSymlinkTarget(linkTarget: String, targetFile: File, canonicalRoot: File, entryName: String) {
            if (linkTarget.startsWith("/")) return
            if (!isSafeRelativeSymlink(linkTarget, targetFile, canonicalRoot)) {
                throw SecurityException("Blocked tar symlink escaping rootfs: $entryName -> $linkTarget")
            }
        }

        internal fun parseExpectedSha256(shaSumsContent: String, targetFilename: String): String? {
            shaSumsContent.lineSequence().forEach { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 2 && (parts[1] == targetFilename || parts[1].endsWith("/$targetFilename"))) {
                    if (parts[0].matches(Regex("[0-9a-fA-F]{64}"))) {
                        return parts[0]
                    }
                }
            }
            return null
        }
    }

    fun setSelectedDistro(distro: DistroType) {
        _selectedDistro.value = distro
        prefs.edit().putString("linux_distro", distro.key).apply()
        if (_state.value.stage == BootstrapStage.IDLE || _state.value.stage == BootstrapStage.FAILED || _state.value.stage == BootstrapStage.COMPLETED) {
            _state.value = _state.value.copy(distro = distro, statusMessage = defaultStatus(distro), errorMessage = null)
        }
    }

    fun getSelectedDistro(): DistroType = _selectedDistro.value

    suspend fun startBootstrap(forceReinstall: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        envManager.ensureBaseDirectories()
        val distro = _selectedDistro.value
        if (!forceReinstall && envManager.isBootstrapped()) {
            _state.value = BootstrapState(
                stage = BootstrapStage.COMPLETED,
                progress = 1f,
                statusMessage = "${distro.displayName} environment is already installed.",
                distro = distro
            )
            return@withContext true
        }

        val archiveFile = File(envManager.tmpDir, if (distro == DistroType.KALI_ROLLING) KALI_ROOTFS_FILENAME else ROOTFS_FILENAME)
        try {
            if (forceReinstall) {
                clearInstalledRootfs()
            }

            val (downloadUrl, expectedSha256, archiveName) = when (distro) {
                DistroType.DEBIAN_BOOKWORM -> {
                    _state.value = BootstrapState(
                        stage = BootstrapStage.FETCHING_METADATA,
                        progress = 0.05f,
                        statusMessage = "Fetching latest verified Debian Bookworm ARM64 build metadata...",
                        distro = distro
                    )
                    val latestBuildPath = resolveLatestBuildPath()
                    val shaSumsText = fetchText("$BASE_URL$latestBuildPath$SHA256_FILENAME")
                    val sha = parseExpectedSha256(shaSumsText, ROOTFS_FILENAME)
                        ?: throw IOException("Could not find SHA-256 checksum for $ROOTFS_FILENAME in $SHA256_FILENAME")
                    Triple("$BASE_URL$latestBuildPath$ROOTFS_FILENAME", sha, ROOTFS_FILENAME)
                }
                DistroType.KALI_ROLLING -> {
                    _state.value = BootstrapState(
                        stage = BootstrapStage.FETCHING_METADATA,
                        progress = 0.05f,
                        statusMessage = "Fetching Kali NetHunter ARM64 rootfs checksum...",
                        distro = distro
                    )
                    val shaSumsText = fetchText(KALI_SHA256_URL)
                    val sha = parseExpectedSha256(shaSumsText, KALI_ROOTFS_FILENAME)
                        ?: throw IOException("Could not find SHA-256 checksum for $KALI_ROOTFS_FILENAME")
                    Triple("$KALI_BASE_URL$KALI_ROOTFS_FILENAME", sha, KALI_ROOTFS_FILENAME)
                }
            }

            // Download with HTTP Range resume support
            downloadWithResume(downloadUrl, archiveFile, distro)

            // Verify SHA-256 integrity before extracting anything
            _state.value = _state.value.copy(
                stage = BootstrapStage.VERIFYING,
                progress = 0.65f,
                statusMessage = "Verifying SHA-256 checksum of $archiveName..."
            )
            val actualSha256 = computeSha256(archiveFile)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                archiveFile.delete()
                throw SecurityException("SHA-256 verification failed! Expected $expectedSha256, got $actualSha256")
            }

            // Extract rootfs safely (with Zip-Slip prevention)
            _state.value = _state.value.copy(
                stage = BootstrapStage.EXTRACTING,
                progress = 0.72f,
                statusMessage = "Extracting ${distro.displayName} root filesystem..."
            )
            extractTarXzSafely(archiveFile, envManager.rootfsDir)

            // Kali NetHunter tarballs wrap files under kali-arm64/; normalize to rootfs root.
            if (distro == DistroType.KALI_ROLLING) {
                normalizeKaliRootfsLayout()
            }

            // Configure DNS, Bash, and distro-specific APT/pkg setup
            _state.value = _state.value.copy(
                stage = BootstrapStage.CONFIGURING,
                progress = 0.92f,
                statusMessage = "Configuring Bash, DNS, APT, and environment..."
            )
            configureLinuxEnvironment(distro)

            envManager.bootstrapMarker.writeText("distro=${distro.key}\nsha256=$expectedSha256\n")
            prefs.edit().putString("linux_distro", distro.key).apply()
            archiveFile.delete()

            _state.value = BootstrapState(
                stage = BootstrapStage.COMPLETED,
                progress = 1f,
                statusMessage = "${distro.displayName} environment ready!",
                distro = distro
            )
            true
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                stage = BootstrapStage.FAILED,
                statusMessage = "Bootstrap failed: ${e.message}",
                errorMessage = e.message ?: "Unknown bootstrap error",
                distro = distro
            )
            false
        }
    }

    fun clearInstalledRootfs() {
        runCatching { envManager.bootstrapMarker.delete() }
        // Remove extracted rootfs contents but keep the rootfs directory itself.
        if (envManager.rootfsDir.exists()) {
            envManager.rootfsDir.listFiles()?.forEach { child ->
                runCatching {
                    if (child.isDirectory) child.deleteRecursively() else child.delete()
                }
            }
        }
        // Remove stale downloaded archives.
        envManager.tmpDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".tar.xz")) runCatching { f.delete() }
        }
    }

    private fun resolveLatestBuildPath(): String {
        val html = fetchText(BASE_URL)
        // Directory hrefs may use literal ':' or URL-encoded '%3A', optionally './'-prefixed,
        // and either single or double quotes.
        val dirRegex = Regex("href=[\"'](?:\\./)?([0-9]{8}_[0-9]{2}(?::|%3[Aa])[0-9]{2}/)[\"']")
        val matches = dirRegex.findAll(html)
            .map { it.groupValues[1] }
            .distinct()
            .sorted()
            .toList()
        if (matches.isNotEmpty()) {
            return matches.last()
        }

        // Fallback: LXD image server CSV index (os;release;arch;variant;build;...).
        val metaIndex = fetchText(META_INDEX_URL)
        val buildDirs = metaIndex.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("debian;bookworm;arm64;default;") }
            .mapNotNull { line ->
                line.removePrefix("debian;bookworm;arm64;default;")
                    .substringBefore(';')
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            .map { build ->
                val normalized = build.replace(Regex("%3[Aa]"), ":")
                if (normalized.endsWith("/")) normalized else "$normalized/"
            }
            .distinct()
            .sorted()
            .toList()

        return buildDirs.lastOrNull()
            ?: throw IOException(
                "No Debian ARM64 Bookworm build directories found in $BASE_URL or $META_INDEX_URL"
            )
    }

    private fun fetchText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "TermuxLite/2.0 (Android)")
        }
        val responseCode = conn.responseCode
        if (responseCode !in 200..299) {
            conn.disconnect()
            throw IOException("HTTP $responseCode while fetching $urlStr")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }


    private fun downloadWithResume(urlStr: String, destFile: File, distro: DistroType) {
        val existingBytes = if (destFile.exists()) destFile.length() else 0L
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            if (existingBytes > 0L) {
                setRequestProperty("Range", "bytes=$existingBytes-")
            }
        }

        val responseCode = conn.responseCode
        val append = responseCode == HttpURLConnection.HTTP_PARTIAL
        val contentLen = conn.contentLengthLong
        val totalBytes = if (append && contentLen > 0) existingBytes + contentLen else contentLen

        if (responseCode == 416) {
            // Range not satisfiable -> already downloaded
            return
        }
        if (responseCode !in listOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL)) {
            throw IOException("HTTP $responseCode while downloading rootfs")
        }

        var downloaded = if (append) existingBytes else 0L
        conn.inputStream.use { input ->
            FileOutputStream(destFile, append).use { output ->
                val buf = ByteArray(16_384)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    val pct = if (totalBytes > 0) 0.10f + 0.52f * (downloaded.toFloat() / totalBytes) else 0.35f
                    _state.value = _state.value.copy(
                        stage = BootstrapStage.DOWNLOADING,
                        progress = pct.coerceIn(0.10f, 0.62f),
                        bytesDownloaded = downloaded,
                        totalBytes = totalBytes,
                        statusMessage = "Downloading ${distro.displayName} (${downloaded / 1024 / 1024} MB)...",
                        distro = distro
                    )
                }
            }
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16_384)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }



    private fun extractTarXzSafely(archiveFile: File, destDir: File) {
        val totalArchiveBytes = archiveFile.length().coerceAtLeast(1L)
        var entriesExtracted = 0
        val deferredHardLinks = mutableListOf<Pair<File, File>>()
        val canonicalRoot = destDir.canonicalFile

        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis).use { bis ->
                XZCompressorInputStream(bis).use { xzis ->
                    TarArchiveInputStream(xzis).use { tais ->
                        var entry: TarArchiveEntry? = tais.nextEntry
                        val buf = ByteArray(16_384)
                        while (entry != null) {
                            val entryName = normalizeTarEntryName(entry.name)
                            val target = resolveSafeTarget(destDir, entryName)
                            if (entry.isDirectory) {
                                ensureParentSafe(target, canonicalRoot, entryName)
                                ensurePathInsideRoot(target.parentFile ?: canonicalRoot, canonicalRoot, entryName)
                                target.mkdirs()
                                ensurePathInsideRoot(target, canonicalRoot, entryName)
                            } else if (entry.isSymbolicLink) {
                                ensureParentSafe(target, canonicalRoot, entryName)
                                val linkTarget = entry.linkName
                                validateTarSymlinkTarget(linkTarget, target, canonicalRoot, entryName)
                                // Absolute symlinks are kept for PRoot (/ maps to rootfs in PRoot).
                                // We never follow them on host when writing subsequent entries.
                                target.parentFile?.mkdirs()
                                ensureParentSafe(target, canonicalRoot, entryName)
                                try {
                                    Files.deleteIfExists(target.toPath())
                                } catch (_: Exception) {
                                }
                                try {
                                    Os.symlink(linkTarget, target.absolutePath)
                                } catch (_: Exception) {
                                }
                            } else if (entry.isLink) {
                                // GNU tar hardlink: defer until regular file targets are extracted.
                                ensureParentSafe(target, canonicalRoot, entryName)
                                val linkTarget = resolveHardlinkTarget(destDir, canonicalRoot, entry.linkName)
                                deferredHardLinks += target to linkTarget
                            } else if (entry.isFile) {
                                ensureParentSafe(target, canonicalRoot, entryName)
                                target.parentFile?.mkdirs()
                                ensureParentSafe(target, canonicalRoot, entryName)
                                try {
                                    Files.deleteIfExists(target.toPath())
                                } catch (_: Exception) {
                                }
                                FileOutputStream(target).use { fos ->
                                    while (true) {
                                        val n = tais.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                    }
                                }
                                ensurePathInsideRoot(target, canonicalRoot, entryName)
                                try {
                                    Os.chmod(target.absolutePath, entry.mode and 0x1FF)
                                } catch (_: Exception) {
                                }
                            }
                            entriesExtracted++
                            if (entriesExtracted % 250 == 0) {
                                val approxProgress = (0.72f + 0.18f * (fis.channel.position().toFloat() / totalArchiveBytes))
                                    .coerceIn(0.72f, 0.90f)
                                _state.value = _state.value.copy(
                                    progress = approxProgress,
                                    statusMessage = "Extracted $entriesExtracted Linux files..."
                                )
                            }
                            entry = tais.nextEntry
                        }
                    }
                }
            }
        }

        // Materialize deferred hardlinks after all regular files exist.
        for ((outFile, targetFile) in deferredHardLinks) {
            ensureParentSafe(outFile, canonicalRoot, outFile.name)
            ensurePathInsideRoot(outFile.parentFile ?: canonicalRoot, canonicalRoot, outFile.name)
            ensurePathInsideRoot(targetFile, canonicalRoot, targetFile.name)
            outFile.parentFile?.mkdirs()
            ensureParentSafe(outFile, canonicalRoot, outFile.name)
            try {
                Files.deleteIfExists(outFile.toPath())
            } catch (_: Exception) {
            }
            val linked = runCatching {
                Os.link(targetFile.absolutePath, outFile.absolutePath)
                true
            }.getOrDefault(false)
            if (!linked) {
                val symlinked = runCatching {
                    Os.symlink(targetFile.absolutePath, outFile.absolutePath)
                    true
                }.getOrDefault(false)
                if (!symlinked && targetFile.exists() && targetFile.isFile) {
                    runCatching {
                        ensureParentSafe(outFile, canonicalRoot, outFile.name)
                        targetFile.copyTo(outFile, overwrite = true)
                        try {
                            Os.chmod(outFile.absolutePath, (Os.stat(targetFile.absolutePath).st_mode and 0x1FF))
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }


    private fun normalizeKaliRootfsLayout() {
        val directBash = File(envManager.rootfsDir, "bin/bash")
        if (directBash.exists()) return
        // Common NetHunter layout: rootfsDir/kali-arm64/{bin,etc,...}
        val candidate = envManager.rootfsDir.listFiles()?.firstOrNull { it.isDirectory && File(it, "bin/bash").exists() }
            ?: File(envManager.rootfsDir, "kali-arm64")
        if (!candidate.exists() || !File(candidate, "bin/bash").exists()) return

        val children = candidate.listFiles() ?: return
        for (child in children) {
            val target = File(envManager.rootfsDir, child.name)
            if (target.exists()) {
                // Merge/replace: remove existing target then move
                runCatching {
                    if (target.isDirectory) target.deleteRecursively() else target.delete()
                }
            }
            val moved = child.renameTo(target)
            if (!moved) {
                // Fallback copy for cross-device moves (unlikely here)
                runCatching {
                    if (child.isDirectory) {
                        target.mkdirs()
                        child.copyRecursively(target, overwrite = true)
                        child.deleteRecursively()
                    } else {
                        child.copyTo(target, overwrite = true)
                        child.delete()
                    }
                }
            }
        }
        runCatching { candidate.deleteRecursively() }
    }
    private fun writeRegularFile(file: File, content: String) {
        file.parentFile?.mkdirs()
        try {
            Files.deleteIfExists(file.toPath())
        } catch (_: Exception) {
            file.delete()
        }
        file.writeText(content)
    }

    private fun configureLinuxEnvironment(distro: DistroType = DistroType.DEBIAN_BOOKWORM) {
        val etcDir = File(envManager.rootfsDir, "etc")
        etcDir.mkdirs()

        // PRoot guard: prevent apt/dpkg from trying to start systemd/init services.
        val policyRc = File(envManager.rootfsDir, "usr/sbin/policy-rc.d")
        writeRegularFile(policyRc, "#!/bin/sh\nexit 101\n")
        try {
            Os.chmod(policyRc.absolutePath, 493) // 0755
        } catch (_: Exception) {
            runCatching { policyRc.setExecutable(true, false) }
        }

        writeRegularFile(File(etcDir, "resolv.conf"), "nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        writeRegularFile(File(etcDir, "hosts"), "127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n")

        val aptDir = File(etcDir, "apt")
        aptDir.mkdirs()
        val sourcesList = File(aptDir, "sources.list")
        when (distro) {
            DistroType.DEBIAN_BOOKWORM -> {
                writeRegularFile(
                    sourcesList,
                    """
                    deb http://deb.debian.org/debian bookworm main contrib non-free-firmware
                    deb http://deb.debian.org/debian bookworm-updates main contrib non-free-firmware
                    deb http://security.debian.org/debian-security bookworm-security main contrib non-free-firmware
                    """.trimIndent() + "\n"
                )
            }
            DistroType.KALI_ROLLING -> {
                val kaliSources = File(aptDir, "sources.list.d/kali.sources")
                if (kaliSources.exists()) {
                    // Kali rootfs already provides deb822 kali.sources; keep it as the only source.
                    // Delete legacy sources.list when it duplicates kali-rolling to prevent apt warnings.
                    if (sourcesList.exists()) {
                        val existing = runCatching { sourcesList.readText() }.getOrDefault("")
                        val hasKaliRolling = existing.contains("kali-rolling")
                        val hasOtherActiveEntries = existing.lineSequence()
                            .map { it.trim() }
                            .any { it.isNotEmpty() && !it.startsWith("#") && !it.contains("kali-rolling") }
                        if (hasKaliRolling && !hasOtherActiveEntries) {
                            runCatching { sourcesList.delete() }
                        } else if (hasKaliRolling) {
                            // Preserve any unrelated active entries, but remove duplicate kali-rolling lines.
                            val cleaned = existing.lineSequence()
                                .filterNot { it.contains("kali-rolling") }
                                .joinToString("\n")
                                .trimEnd() + "\n"
                            writeRegularFile(sourcesList, cleaned)
                        }
                    }
                } else {
                    // Fallback only when modern kali.sources is missing.
                    writeRegularFile(
                        sourcesList,
                        "deb http://http.kali.org/kali kali-rolling main contrib non-free non-free-firmware\n"
                    )
                }
            }
        }

        // Keep dpkg in a clean state on interrupted bootstrap/apt runs.
        writeRegularFile(
            File(etcDir, "profile.d/termuxlite-repair.sh"),
            """
            if [ -f /var/lib/dpkg/lock-frontend ] || [ -d /var/lib/dpkg/updates ] && [ "$(ls -A /var/lib/dpkg/updates 2>/dev/null)" ]; then
              if command -v dpkg >/dev/null 2>&1; then
                dpkg --configure -a >/dev/null 2>&1 || true
              fi
            fi
            """.trimIndent() + "\n"
        )

        val distroPrompt = if (distro == DistroType.KALI_ROLLING) "kali" else "debian"
        val bashrcContent = """
            export TERM=xterm-256color
            export COLORTERM=truecolor
            export LANG=C.UTF-8
            export LC_ALL=C.UTF-8
            export HOME=/home/termuxlite
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/home/termuxlite/.local/bin:/home/termuxlite/bin
            export TERMUXLITE_BRIDGE_PORT=${'$'}{TERMUXLITE_BRIDGE_PORT:-8765}
            export HISTFILE=~/.bash_history
            export HISTSIZE=5000
            export HISTFILESIZE=10000
            shopt -s histappend
            alias ls='ls --color=auto'
            alias ll='ls -la --color=auto'
            if [ "$(id -u)" = "0" ]; then
              PS1='\[\e[1;32m\]${distroPrompt}\[\e[0m\]:\[\e[1;34m\]\w\[\e[0m\]# '
            else
              PS1='\[\e[1;32m\]${distroPrompt}\[\e[0m\]:\[\e[1;34m\]\w\[\e[0m\]$ '
            fi
            # Auto-repair interrupted dpkg configuration once per interactive shell.
            if command -v dpkg >/dev/null 2>&1 && [ -d /var/lib/dpkg/updates ] && [ "$(ls -A /var/lib/dpkg/updates 2>/dev/null)" ]; then
              dpkg --configure -a >/dev/null 2>&1 || true
            fi
        """.trimIndent() + "\n"

        File(envManager.homeDir, ".bashrc").writeText(bashrcContent)
        File(envManager.homeDir, ".bash_profile").writeText("[ -f ~/.bashrc ] && . ~/.bashrc\n")

        // Create pkg wrapper inside /usr/local/bin/pkg
        val localBin = File(envManager.rootfsDir, "usr/local/bin")
        localBin.mkdirs()
        val pkgScript = File(localBin, "pkg")
        pkgScript.writeText(
            """
            #!/bin/bash
            set -e
            case "${'$'}1" in
              update) shift; exec apt-get update "${'$'}@" ;;
              upgrade) shift; exec apt-get upgrade -y "${'$'}@" ;;
              install) shift; exec apt-get install -y "${'$'}@" ;;
              remove|uninstall) shift; exec apt-get remove -y "${'$'}@" ;;
              search) shift; exec apt-cache search "${'$'}@" ;;
              show) shift; exec apt-cache show "${'$'}@" ;;
              list) shift; exec apt list "${'$'}@" ;;
              *)
                echo "TermuxLite pkg wrapper -> APT (${distro.displayName})"
                echo "Usage: pkg {update|upgrade|install|remove|search|show|list} [args]"
                exit 1
                ;;
            esac
            """.trimIndent() + "\n"
        )
        try {
            Os.chmod(pkgScript.absolutePath, 493) // 0755
        } catch (_: Exception) {
        }
    }
}
