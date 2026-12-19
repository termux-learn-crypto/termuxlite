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
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.AtomicMoveNotSupportedException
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

        // TAR extraction safety limits (generous for full Kali minimal rootfs)
        internal const val MAX_TAR_ENTRY_COUNT: Int = 250_000
        internal const val MAX_TAR_TOTAL_BYTES: Long = 4L * 1024L * 1024L * 1024L // 4 GB
        internal const val MAX_TAR_ENTRY_BYTES: Long = 512L * 1024L * 1024L // 512 MB

        private fun defaultStatus(distro: DistroType): String = when (distro) {
            DistroType.DEBIAN_BOOKWORM -> "Ready to initialize Debian 12 (Bookworm) ARM64 userspace."
            DistroType.KALI_ROLLING -> "Ready to initialize Kali Linux (Rootless NetHunter ARM64) userspace."
        }

        fun resolveSafeTarget(rootDir: File, entryName: String): File {
            val cleanName = normalizeTarEntryName(entryName)
            if (cleanName.isEmpty()) return rootDir
            if (cleanName.contains('\u0000')) {
                throw SecurityException("Blocked tar entry with NUL byte: $entryName")
            }
            if (cleanName.startsWith("/")) {
                throw SecurityException("Blocked absolute tar entry path: $entryName")
            }
            val segments = cleanName.split('/')
            if (segments.any { it == ".." || it.isEmpty() || it == "." }) {
                // "." segments are harmless after normalize but reject suspicious empties/".."
                if (segments.any { it == ".." || it.isEmpty() }) {
                    throw SecurityException("Blocked tar path traversal entry: $entryName")
                }
            }
            val rootPath = rootDir.toPath().toAbsolutePath().normalize()
            val targetPath = rootPath.resolve(cleanName).normalize()
            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Blocked Zip-Slip path traversal entry: $entryName")
            }
            return targetPath.toFile()
        }

        internal fun isInsideCanonicalRoot(path: File, canonicalRoot: File): Boolean {
            val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
            val p = path.toPath().toAbsolutePath().normalize()
            return p.startsWith(rootPath)
        }

        internal fun ensurePathInsideRoot(path: File, canonicalRoot: File, entryName: String) {
            val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
            val canonical = path.toPath().toAbsolutePath().normalize()
            if (!canonical.startsWith(rootPath)) {
                throw SecurityException("Blocked tar entry escaping rootfs: $entryName -> $canonical")
            }
            // Also verify realpath for existing targets.
            val real = runCatching { path.toPath().toRealPath() }.getOrNull()
            if (real != null && !real.startsWith(rootPath.toRealPath(LinkOption.NOFOLLOW_LINKS).let { runCatching { canonicalRoot.toPath().toRealPath() }.getOrDefault(rootPath) })) {
                throw SecurityException("Blocked tar entry escaping rootfs (real path): $entryName -> $real")
            }
        }

        private fun realRootPath(canonicalRoot: File) =
            runCatching { canonicalRoot.toPath().toRealPath() }.getOrDefault(canonicalRoot.toPath().toAbsolutePath().normalize())

        /**
         * Walk existing segments strictly below rootfsRoot down to target's parent directory.
         * If an intermediate component is a symlink, resolve it strictly within rootfsRoot with a loop limit.
         * Fails with IOException if it escapes or cannot be verified.
         */
        internal fun ensureParentSafe(target: File, canonicalRoot: File, entryName: String) {
            val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
            val realRoot = realRootPath(canonicalRoot)
            val targetPath = target.toPath().toAbsolutePath().normalize()
            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Blocked tar entry outside rootfs: $entryName")
            }

            val rel = rootPath.relativize(targetPath)
            var current = rootPath
            val maxSegments = rel.nameCount + 8
            for (i in 0 until rel.nameCount - 1) { // walk to parent only
                current = current.resolve(rel.getName(i)).normalize()
                if (!current.startsWith(rootPath)) {
                    throw IOException("Blocked tar entry path escape: $entryName")
                }
                if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue
                if (Files.isSymbolicLink(current)) {
                    // Resolve symlink chain strictly within rootfs with loop limit.
                    var resolved = current
                    var hops = 0
                    while (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(resolved)) {
                        hops++
                        if (hops > maxSegments) {
                            throw IOException("Blocked symlink loop while validating tar entry: $entryName")
                        }
                        val linkTarget = Files.readSymbolicLink(resolved)
                        resolved = if (linkTarget.isAbsolute) {
                            // Absolute symlink on host points outside rootfs; disallow traversal through it.
                            val asString = linkTarget.toString()
                            // Map PRoot-style absolute only if explicitly inside rootfs canonical path is impossible on host;
                            // safest is to reject host traversal through absolute symlink components.
                            throw IOException("Blocked tar entry through absolute symlink parent: $entryName -> $asString")
                        } else {
                            resolved.parent.resolve(linkTarget).normalize()
                        }
                        if (!resolved.startsWith(rootPath)) {
                            throw IOException("Blocked tar entry through symlinked parent outside rootfs: $entryName")
                        }
                    }
                    val real = runCatching { current.toRealPath() }.getOrNull()
                        ?: throw IOException("Cannot verify symlinked parent for tar entry: $entryName")
                    if (!real.startsWith(realRoot)) {
                        throw IOException("Blocked tar entry through symlinked parent outside rootfs: $entryName")
                    }
                } else {
                    val real = runCatching { current.toRealPath() }.getOrNull()
                        ?: throw IOException("Cannot verify parent path for tar entry: $entryName")
                    if (!real.startsWith(realRoot)) {
                        throw IOException("Blocked tar entry through parent outside rootfs: $entryName")
                    }
                }
            }

            val parent = targetPath.parent ?: rootPath
            val parentReal = runCatching { parent.toRealPath() }.getOrNull()
            if (parentReal != null && !parentReal.startsWith(realRoot)) {
                throw IOException("Blocked tar entry with canonical parent outside rootfs: $entryName")
            }
        }

        internal fun normalizeTarEntryName(entryName: String): String {
            var cleanName = entryName.replace('\u0000', ' ').trim()
            cleanName = cleanName.removePrefix("./")
            while (cleanName.startsWith("/")) cleanName = cleanName.removePrefix("/")
            if (cleanName.startsWith("kali-arm64/")) {
                cleanName = cleanName.removePrefix("kali-arm64/")
                while (cleanName.startsWith("/")) cleanName = cleanName.removePrefix("/")
            }
            // normalize away internal . segments but preserve .. for rejection
            val parts = cleanName.split('/')
            val kept = mutableListOf<String>()
            for (p in parts) {
                if (p.isEmpty() || p == ".") continue
                kept.add(p)
            }
            return kept.joinToString("/")
        }

        internal fun resolveHardlinkTarget(rootfsDir: File, canonicalRoot: File, entryLinkName: String): File {
            val linkName = entryLinkName
            if (linkName.isBlank() || linkName.contains('\u0000')) {
                throw IOException("Invalid hardlink target: $entryLinkName")
            }
            val target = resolveSafeTarget(rootfsDir, linkName)
            ensureParentSafe(target, canonicalRoot, linkName)
            val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
            val targetPath = target.toPath().toAbsolutePath().normalize()
            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Blocked hardlink target outside rootfs: $entryLinkName")
            }
            return target
        }

        internal fun isSafeRelativeSymlink(linkTarget: String, targetFile: File, canonicalRoot: File): Boolean {
            return runCatching {
                val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
                val parent = (targetFile.parentFile ?: canonicalRoot).toPath().toAbsolutePath().normalize()
                val resolved = parent.resolve(linkTarget).normalize()
                resolved.startsWith(rootPath)
            }.getOrDefault(false)
        }

        internal fun validateTarSymlinkTarget(linkTarget: String, targetFile: File, canonicalRoot: File, entryName: String) {
            if (linkTarget.isBlank() || linkTarget.contains('\u0000')) {
                throw IOException("Blocked invalid symlink target for $entryName")
            }
            val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
            if (linkTarget.startsWith("/")) {
                val allowedAbsolute = setOf(
                    "/proc/self/mounts",
                    "/proc/mounts",
                    "/proc/self/fd",
                    "/proc/self/fd/0",
                    "/proc/self/fd/1",
                    "/proc/self/fd/2",
                    "/dev/null"
                )
                if (linkTarget in allowedAbsolute) return
                // Treat absolute target as rootfs-relative and validate lexical containment.
                val resolved = rootPath.resolve(linkTarget.removePrefix("/")).normalize()
                if (!resolved.startsWith(rootPath)) {
                    throw IOException("Blocked absolute symlink escaping rootfs: $entryName -> $linkTarget")
                }
                return
            }

            val parent = (targetFile.parentFile ?: canonicalRoot).toPath().toAbsolutePath().normalize()
            val resolved = parent.resolve(linkTarget).normalize()
            if (!resolved.startsWith(rootPath)) {
                throw IOException("Blocked relative symlink escaping rootfs: $entryName -> $linkTarget")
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
            setRequestProperty("User-Agent", "KaliRootless/2.0 (Android)")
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



    internal fun ensureSafeRegularFileTarget(targetPath: java.nio.file.Path, entryName: String) {
        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(targetPath)) {
                try {
                    Files.deleteIfExists(targetPath)
                } catch (e: Exception) {
                    throw IOException("Failed to remove symlinked regular-file target for $entryName", e)
                }
            } else if (Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Refusing to overwrite directory with regular file: $entryName")
            }
        }
    }

    internal fun ensureSafeSymlinkTarget(targetPath: java.nio.file.Path, entryName: String) {
        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Refusing to overwrite directory with symlink: $entryName")
            }
            try {
                Files.deleteIfExists(targetPath)
            } catch (e: Exception) {
                throw IOException("Failed to remove existing path before symlink creation for $entryName", e)
            }
        }
    }

    internal fun writeRegularFileSafely(
        input: TarArchiveInputStream,
        targetPath: java.nio.file.Path,
        mode: Int,
        entryName: String,
        maxEntryBytes: Long = MAX_TAR_ENTRY_BYTES,
        maxTotalBytes: Long = MAX_TAR_TOTAL_BYTES,
        totalBytesRead: LongArray? = null
    ): Long {
        val parent = targetPath.parent ?: throw IOException("Missing parent directory for $entryName")
        Files.createDirectories(parent)
        ensureSafeRegularFileTarget(targetPath, entryName)

        val tempPath = Files.createTempFile(parent, ".tmp-extract-", ".part")
        var moved = false
        var entryBytes = 0L
        try {
            Files.newOutputStream(tempPath, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { out ->
                val buf = ByteArray(16_384)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    entryBytes += n.toLong()
                    if (entryBytes > maxEntryBytes) {
                        throw IOException("TAR entry exceeded max size ($maxEntryBytes bytes): $entryName")
                    }
                    if (totalBytesRead != null) {
                        totalBytesRead[0] = totalBytesRead[0] + n.toLong()
                        if (totalBytesRead[0] > maxTotalBytes) {
                            throw IOException("TAR extraction exceeded total size limit ($maxTotalBytes bytes): $entryName")
                        }
                    }
                    out.write(buf, 0, n)
                }
                out.flush()
            }
            try {
                Os.chmod(tempPath.toString(), mode and 0x1FF)
            } catch (e: Exception) {
                throw IOException("Failed to apply mode for $entryName", e)
            }
            try {
                Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                moved = true
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING)
                moved = true
            }
        } finally {
            if (!moved) {
                runCatching { Files.deleteIfExists(tempPath) }
            }
        }
        return entryBytes
    }

    private fun extractTarXzSafely(archiveFile: File, destDir: File) {
        val totalArchiveBytes = archiveFile.length().coerceAtLeast(1L)
        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis).use { bis ->
                XZCompressorInputStream(bis).use { xzis ->
                    TarArchiveInputStream(xzis).use { tais ->
                        extractTarArchiveSafely(
                            tais = tais,
                            destDir = destDir,
                            totalArchiveBytes = totalArchiveBytes,
                            positionProvider = { fis.channel.position() }
                        )
                    }
                }
            }
        }
    }

    internal fun extractTarArchiveSafely(
        tais: TarArchiveInputStream,
        destDir: File,
        totalArchiveBytes: Long = 1L,
        positionProvider: () -> Long = { 0L }
    ) {
        var entriesExtracted = 0
        val deferredHardLinks = mutableListOf<Triple<File, String, String>>() // outFile, linkName, entryName
        val canonicalRoot = destDir.canonicalFile
        val rootPath = canonicalRoot.toPath().toAbsolutePath().normalize()
        val rootReal = runCatching { canonicalRoot.toPath().toRealPath() }.getOrDefault(rootPath)
        val totalBytesRead = longArrayOf(0L)

        var entry: TarArchiveEntry? = tais.nextEntry
        while (entry != null) {
            entriesExtracted++
            if (entriesExtracted > MAX_TAR_ENTRY_COUNT) {
                throw IOException("TAR archive has too many entries (>$MAX_TAR_ENTRY_COUNT)")
            }

            val entryName = normalizeTarEntryName(entry.name)
            val target = resolveSafeTarget(destDir, entryName)
            val targetPath = target.toPath().toAbsolutePath().normalize()
            if (!targetPath.startsWith(rootPath)) {
                throw SecurityException("Blocked tar entry outside rootfs: $entryName")
            }

            if (entry.isDirectory) {
                ensureParentSafe(target, canonicalRoot, entryName)
                if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(targetPath)) {
                    throw IOException("Refusing to create directory through symlink: $entryName")
                }
                Files.createDirectories(targetPath)
                val real = runCatching { targetPath.toRealPath() }.getOrNull()
                    ?: throw IOException("Cannot verify extracted directory: $entryName")
                if (!real.startsWith(rootReal)) {
                    throw IOException("Extracted directory escaped rootfs: $entryName")
                }
            } else if (entry.isSymbolicLink) {
                ensureParentSafe(target, canonicalRoot, entryName)
                val linkTarget = entry.linkName
                validateTarSymlinkTarget(linkTarget, target, canonicalRoot, entryName)
                val parent = targetPath.parent ?: throw IOException("Missing parent for symlink: $entryName")
                Files.createDirectories(parent)
                ensureParentSafe(target, canonicalRoot, entryName)
                ensureSafeSymlinkTarget(targetPath, entryName)
                try {
                    Os.symlink(linkTarget, targetPath.toString())
                } catch (e: Exception) {
                    throw IOException("Failed to create symlink for $entryName -> $linkTarget", e)
                }
            } else if (entry.isLink) {
                ensureParentSafe(target, canonicalRoot, entryName)
                // Validate target now; materialize after regular files are extracted.
                resolveHardlinkTarget(destDir, canonicalRoot, entry.linkName)
                deferredHardLinks += Triple(target, entry.linkName, entryName)
            } else if (entry.isFile) {
                if (entry.size >= 0 && entry.size > MAX_TAR_ENTRY_BYTES) {
                    throw IOException("TAR entry too large: $entryName (${entry.size} bytes)")
                }
                ensureParentSafe(target, canonicalRoot, entryName)
                val written = writeRegularFileSafely(
                    input = tais,
                    targetPath = targetPath,
                    mode = entry.mode,
                    entryName = entryName,
                    maxEntryBytes = MAX_TAR_ENTRY_BYTES,
                    maxTotalBytes = MAX_TAR_TOTAL_BYTES,
                    totalBytesRead = totalBytesRead
                )
                if (entry.size >= 0 && written != entry.size) {
                    throw IOException("TAR entry size mismatch: $entryName (declared=${entry.size}, actual=$written)")
                }
                val real = runCatching { targetPath.toRealPath() }.getOrNull()
                    ?: throw IOException("Cannot verify extracted file: $entryName")
                if (!real.startsWith(rootReal)) {
                    throw IOException("Extracted file escaped rootfs: $entryName")
                }
            }

            if (entriesExtracted % 250 == 0) {
                val approxProgress = (0.72f + 0.18f * (positionProvider().toFloat() / totalArchiveBytes))
                    .coerceIn(0.72f, 0.90f)
                _state.value = _state.value.copy(
                    progress = approxProgress,
                    statusMessage = "Extracted $entriesExtracted Linux files..."
                )
            }
            entry = tais.nextEntry
        }

        // Materialize deferred hardlinks after all regular files exist.
        for ((outFile, linkName, entryName) in deferredHardLinks) {
            val outPath = outFile.toPath().toAbsolutePath().normalize()
            ensureParentSafe(outFile, canonicalRoot, entryName)
            val targetFile = resolveHardlinkTarget(destDir, canonicalRoot, linkName)
            val targetPath = targetFile.toPath().toAbsolutePath().normalize()
            if (!outPath.startsWith(rootPath) || !targetPath.startsWith(rootPath)) {
                throw IOException("Blocked hardlink outside rootfs: $entryName")
            }
            if (Files.exists(outPath, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isDirectory(outPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Refusing to overwrite directory with hardlink: $entryName")
                }
                try {
                    Files.deleteIfExists(outPath)
                } catch (e: Exception) {
                    throw IOException("Failed to remove existing path before hardlink creation: $entryName", e)
                }
            }
            val parent = outPath.parent ?: throw IOException("Missing parent for hardlink: $entryName")
            Files.createDirectories(parent)
            ensureParentSafe(outFile, canonicalRoot, entryName)

            val linked = runCatching {
                Os.link(targetFile.absolutePath, outFile.absolutePath)
                true
            }.getOrDefault(false)
            if (!linked) {
                // PRoot-safe fallback: NEVER create a symlink to an absolute Android host path.
                // Compute a relative symlink target and validate it stays inside rootfsRoot.
                val linkParent = outPath.parent ?: rootPath
                val relativeTarget = try {
                    linkParent.relativize(targetPath).normalize().toString()
                } catch (_: Exception) {
                    null
                }
                val relativeResolved = relativeTarget?.let { runCatching { linkParent.resolve(it).normalize() }.getOrNull() }
                val relativeSafe = !relativeTarget.isNullOrBlank() && relativeResolved != null && relativeResolved.startsWith(rootPath)

                if (relativeSafe) {
                    try {
                        Os.symlink(relativeTarget, outPath.toString())
                    } catch (e: Exception) {
                        // Fall back to safe copy if symlink fails.
                        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                            try {
                                Files.copy(targetPath, outPath, StandardCopyOption.REPLACE_EXISTING)
                                runCatching {
                                    val st = Os.stat(targetFile.absolutePath)
                                    Os.chmod(outFile.absolutePath, st.st_mode and 0x1FF)
                                }
                            } catch (ce: Exception) {
                                throw IOException("Failed to materialize hardlink fallback for $entryName -> $linkName", ce)
                            }
                        } else {
                            throw IOException("Failed to create relative hardlink fallback for $entryName -> $linkName", e)
                        }
                    }
                } else if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.copy(targetPath, outPath, StandardCopyOption.REPLACE_EXISTING)
                        runCatching {
                            val st = Os.stat(targetFile.absolutePath)
                            Os.chmod(outFile.absolutePath, st.st_mode and 0x1FF)
                        }
                    } catch (e: Exception) {
                        throw IOException("Failed to materialize hardlink fallback for $entryName -> $linkName", e)
                    }
                } else {
                    throw IOException("Failed to create hardlink for $entryName -> $linkName (no safe relative fallback)")
                }
            }

            val realOut = runCatching { outPath.toRealPath() }.getOrNull()
            if (realOut != null && !realOut.startsWith(rootReal)) {
                throw IOException("Hardlink escaped rootfs: $entryName")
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
                echo "KaliRootless pkg wrapper -> APT (${distro.displayName})"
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
