package com.termuxlite.app.linux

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

data class BootstrapState(
    val stage: BootstrapStage = BootstrapStage.IDLE,
    val progress: Float = 0f,
    val statusMessage: String = "Ready to initialize Debian ARM64 userspace.",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null
)

class DebianBootstrapManager(private val envManager: LinuxEnvironmentManager) {

    private val _state = MutableStateFlow(BootstrapState())
    val state: StateFlow<BootstrapState> = _state.asStateFlow()

    companion object {
        // Official Linux Containers Debian Bookworm ARM64 rootfs index
        const val BASE_URL = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/"
        const val META_INDEX_URL = "https://images.linuxcontainers.org/meta/1.0/index-system"
        const val ROOTFS_FILENAME = "rootfs.tar.xz"
        const val SHA256_FILENAME = "SHA256SUMS"
    }

    suspend fun startBootstrap(forceReinstall: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        envManager.ensureBaseDirectories()
        if (!forceReinstall && envManager.isBootstrapped()) {
            _state.value = BootstrapState(
                stage = BootstrapStage.COMPLETED,
                progress = 1f,
                statusMessage = "Debian ARM64 environment is already installed."
            )
            return@withContext true
        }

        val archiveFile = File(envManager.tmpDir, ROOTFS_FILENAME)
        try {
            _state.value = BootstrapState(
                stage = BootstrapStage.FETCHING_METADATA,
                progress = 0.05f,
                statusMessage = "Fetching latest verified Debian Bookworm ARM64 build metadata..."
            )
            val latestBuildPath = resolveLatestBuildPath()
            val shaSumsText = fetchText("$BASE_URL$latestBuildPath$SHA256_FILENAME")
            val expectedSha256 = parseExpectedSha256(shaSumsText, ROOTFS_FILENAME)
                ?: throw IOException("Could not find SHA-256 checksum for $ROOTFS_FILENAME in $SHA256_FILENAME")

            // Download with HTTP Range resume support
            downloadWithResume("$BASE_URL$latestBuildPath$ROOTFS_FILENAME", archiveFile)

            // Verify SHA-256 integrity before extracting anything
            _state.value = _state.value.copy(
                stage = BootstrapStage.VERIFYING,
                progress = 0.65f,
                statusMessage = "Verifying SHA-256 checksum of rootfs archive..."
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
                statusMessage = "Extracting Debian ARM64 root filesystem..."
            )
            extractTarXzSafely(archiveFile, envManager.rootfsDir)

            // Configure Debian APT, DNS, Bash, and pkg wrapper
            _state.value = _state.value.copy(
                stage = BootstrapStage.CONFIGURING,
                progress = 0.92f,
                statusMessage = "Configuring Bash, APT repositories, and environment..."
            )
            configureLinuxEnvironment()

            envManager.bootstrapMarker.writeText("debian-bookworm-arm64\nsha256=$expectedSha256\n")
            archiveFile.delete()

            _state.value = BootstrapState(
                stage = BootstrapStage.COMPLETED,
                progress = 1f,
                statusMessage = "Debian ARM64 Linux environment ready!"
            )
            true
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                stage = BootstrapStage.FAILED,
                statusMessage = "Bootstrap failed: ${e.message}",
                errorMessage = e.message ?: "Unknown bootstrap error"
            )
            false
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

    fun parseExpectedSha256(shaSumsContent: String, targetFilename: String): String? {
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

    private fun downloadWithResume(urlStr: String, destFile: File) {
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
                        statusMessage = "Downloading Debian ARM64 (${downloaded / 1024 / 1024} MB)..."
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

    fun resolveSafeTarget(rootDir: File, entryName: String): File {
        val cleanName = entryName.removePrefix("./").trimStart('/')
        val rootPath = rootDir.toPath().toAbsolutePath().normalize()
        val targetPath = rootPath.resolve(cleanName).normalize()
        if (!targetPath.startsWith(rootPath)) {
            throw SecurityException("Blocked Zip-Slip path traversal entry: $entryName")
        }
        return targetPath.toFile()
    }

    private fun extractTarXzSafely(archiveFile: File, destDir: File) {
        val totalArchiveBytes = archiveFile.length().coerceAtLeast(1L)
        var entriesExtracted = 0

        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis).use { bis ->
                XZCompressorInputStream(bis).use { xzis ->
                    TarArchiveInputStream(xzis).use { tais ->
                        var entry: TarArchiveEntry? = tais.nextEntry
                        val buf = ByteArray(16_384)
                        while (entry != null) {
                            val target = resolveSafeTarget(destDir, entry.name)
                            if (entry.isDirectory) {
                                target.mkdirs()
                            } else if (entry.isSymbolicLink) {
                                target.parentFile?.mkdirs()
                                try {
                                    Files.deleteIfExists(target.toPath())
                                } catch (_: Exception) {
                                }
                                try {
                                    Os.symlink(entry.linkName, target.absolutePath)
                                } catch (_: Exception) {
                                }
                            } else if (entry.isFile) {
                                target.parentFile?.mkdirs()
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

    private fun configureLinuxEnvironment() {
        val etcDir = File(envManager.rootfsDir, "etc")
        etcDir.mkdirs()

        writeRegularFile(File(etcDir, "resolv.conf"), "nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        writeRegularFile(File(etcDir, "hosts"), "127.0.0.1 localhost\n::1 localhost\n")

        val aptDir = File(etcDir, "apt")
        aptDir.mkdirs()
        writeRegularFile(
            File(aptDir, "sources.list"),
            """
            deb http://deb.debian.org/debian bookworm main contrib non-free-firmware
            deb http://deb.debian.org/debian bookworm-updates main contrib non-free-firmware
            deb http://security.debian.org/debian-security bookworm-security main contrib non-free-firmware
            """.trimIndent() + "\n"
        )

        val bashrcContent = """
            export TERM=xterm-256color
            export COLORTERM=truecolor
            export LANG=C.UTF-8
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export HISTFILE=~/.bash_history
            export HISTSIZE=5000
            export HISTFILESIZE=10000
            shopt -s histappend
            alias ls='ls --color=auto'
            alias ll='ls -la'
            PS1='\[\e[1;32m\]termuxlite\[\e[0m\]:\[\e[1;34m\]\w\[\e[0m\]\$ '
        """.trimIndent() + "\n"

        File(envManager.homeDir, ".bashrc").writeText(bashrcContent)
        File(envManager.homeDir, ".bash_profile").writeText("if [ -f ~/.bashrc ]; then . ~/.bashrc; fi\n")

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
                echo "TermuxLite pkg wrapper -> Debian APT"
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
