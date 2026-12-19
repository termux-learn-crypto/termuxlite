package com.termuxlite.app.linux

import android.content.Context
import com.termuxlite.app.service.TerminalService
import java.io.File

data class LinuxEnvironmentStatus(
    val isBootstrapped: Boolean,
    val hasProot: Boolean,
    val prootPath: String?,
    val rootfsPath: String,
    val homePath: String,
    val usrPath: String,
    val tmpPath: String,
    val varPath: String,
    val architecture: String
)

class LinuxEnvironmentManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("termuxlite_prefs", Context.MODE_PRIVATE)

    // Required Linux environment directories under /data/data/com.termuxlite.app/files/
    val filesDir: File = context.filesDir
    val usrDir: File = File(filesDir, "usr")
    val homeDir: File = File(filesDir, "home")
    val tmpDir: File = File(filesDir, "tmp")
    val varDir: File = File(filesDir, "var")
    val rootfsDir: File = File(usrDir, "var/lib/rootfs/debian-arm64")
    val bootstrapMarker: File = File(varDir, ".debian_bootstrap_complete")
    val nativeLibDir: File = File(context.applicationInfo.nativeLibraryDir)
    val binDir: File = File(homeDir, "bin")

    fun getInstalledDistro(): DistroType {
        // Prefer marker content (source of truth for installed rootfs), fall back to pref.
        val fromMarker = runCatching {
            if (bootstrapMarker.exists()) {
                val line = bootstrapMarker.readLines().firstOrNull { it.startsWith("distro=") }
                line?.substringAfter("distro=")?.trim()
            } else null
        }.getOrNull()
        return DistroType.fromKey(fromMarker ?: prefs.getString("linux_distro", DistroType.DEBIAN_BOOKWORM.key))
    }

    fun ensureBaseDirectories() {
        listOf(usrDir, homeDir, tmpDir, varDir, rootfsDir, File(usrDir, "bin"), binDir).forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
        }
        installBridgeScripts()
        ensureBridgePathInBashrc()
    }

    /**
     * Older bootstraps reset PATH in ~/.bashrc, which hides the bridge helpers in
     * ~/bin. Append a one-time guard so `clip`, `toast`, ... stay reachable.
     */
    private fun ensureBridgePathInBashrc() {
        val bashrc = File(homeDir, ".bashrc")
        if (!bashrc.exists()) return
        val marker = "# termuxlite-bridge-path"
        val content = runCatching { bashrc.readText() }.getOrNull() ?: return
        if (content.contains(marker)) return
        runCatching {
            bashrc.appendText(
                "\n$marker\n" +
                    "export PATH=/home/termuxlite/bin:\$PATH\n" +
                    "export TERMUXLITE_BRIDGE_PORT=\${TERMUXLITE_BRIDGE_PORT:-${TerminalService.BRIDGE_PORT}}\n"
            )
        }
    }

    /**
     * Installs the TermuxLite bridge helper scripts into ~/bin so they are available
     * as `clip`, `openurl`, `toast`, `battery`, `vibrate`, `notify`, `share` and
     * `termux-setup-storage` inside the Debian environment.
     */
    private fun installBridgeScripts() {
        val assetNames = runCatching { context.assets.list("scripts")?.toList() }.getOrNull() ?: return
        assetNames.filter { it.endsWith(".py") }.forEach { assetName ->
            // `_common.py` is a shared module imported by the other helpers, so keep its
            // .py extension. Every other asset becomes an extensionless command in ~/bin.
            val commandName = if (assetName == "_common.py") assetName else assetName.removeSuffix(".py")
            val target = File(binDir, commandName)
            val raw = runCatching {
                context.assets.open("scripts/$assetName").bufferedReader().use { it.readText() }
            }.getOrNull() ?: return@forEach
            val content = if (assetName == "_common.py") patchBridgeCommonScript(raw) else raw
            if (!target.exists() || runCatching { target.readText() }.getOrNull() != content) {
                runCatching {
                    target.writeText(content)
                    target.setExecutable(true)
                }
            }
        }
    }

    /**
     * Injects bridge token header support into the shared Python helper script.
     * The token is read from env (KALIROOTLESS_BRIDGE_TOKEN) and sent as X-Bridge-Token.
     */
    private fun patchBridgeCommonScript(content: String): String {
        if (content.contains("X-Bridge-Token")) return content
        val needle = """def post(path, data=b"", content_type="text/plain"):
    req = urllib.request.Request(url(path), data=data, method="POST")
    req.add_header("Content-Type", content_type)
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")"""
        val replacement = """def _bridge_token():
    return os.environ.get("${TerminalService.BRIDGE_TOKEN_ENV}", "")


def _apply_bridge_headers(req):
    token = _bridge_token()
    if token:
        req.add_header("X-Bridge-Token", token)


def post(path, data=b"", content_type="text/plain"):
    req = urllib.request.Request(url(path), data=data, method="POST")
    req.add_header("Content-Type", content_type)
    _apply_bridge_headers(req)
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")"""
        var patched = if (content.contains(needle)) content.replace(needle, replacement) else content

        val getNeedle = """def get(path):
    req = urllib.request.Request(url(path), method="GET")
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")"""
        val getReplacement = """def get(path):
    req = urllib.request.Request(url(path), method="GET")
    _apply_bridge_headers(req)
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")"""
        if (patched.contains(getNeedle)) patched = patched.replace(getNeedle, getReplacement)
        return patched
    }

    fun isBootstrapped(): Boolean {
        return bootstrapMarker.exists() && File(rootfsDir, "bin/bash").exists()
    }

    fun findProotBinary(): File? {
        // Primary: APK nativeLibraryDir (W^X / SELinux executable on Android 10+)
        val bundledProot = File(nativeLibDir, "libproot.so")
        if (bundledProot.exists() && bundledProot.canExecute()) {
            return bundledProot
        }
        // Fallback: usr/bin/proot
        val localProot = File(usrDir, "bin/proot")
        if (localProot.exists() && localProot.canExecute()) {
            return localProot
        }
        return null
    }

    fun getStatus(): LinuxEnvironmentStatus {
        val proot = findProotBinary()
        return LinuxEnvironmentStatus(
            isBootstrapped = isBootstrapped(),
            hasProot = proot != null,
            prootPath = proot?.absolutePath,
            rootfsPath = rootfsDir.absolutePath,
            homePath = homeDir.absolutePath,
            usrPath = usrDir.absolutePath,
            tmpPath = tmpDir.absolutePath,
            varPath = varDir.absolutePath,
            architecture = System.getProperty("os.arch") ?: "aarch64"
        )
    }

    /**
     * Builds the command and environment to launch Bash inside Debian ARM64 via PRoot.
     * Falls back to Android's /system/bin/sh only when PRoot/Debian is not yet installed.
     */
    fun buildShellLaunchSpec(): ShellLaunchSpec {
        ensureBaseDirectories()
        val proot = findProotBinary()
        val bashInRootfs = File(rootfsDir, "bin/bash")

        // Expose Android shared storage inside the Linux environment when available.
        val sharedStorage = File("/sdcard")

        if (proot != null && isBootstrapped() && bashInRootfs.exists()) {
            val args = buildList {
                add(proot.absolutePath)
                add("-0")
                add("--link2symlink")
                add("-r"); add(rootfsDir.absolutePath)
                add("-b"); add("/dev")
                add("-b"); add("/proc")
                add("-b"); add("/sys")
                add("-b"); add("${homeDir.absolutePath}:/home/termuxlite")
                add("-b"); add("${tmpDir.absolutePath}:/tmp")
                if (sharedStorage.exists() && sharedStorage.canRead()) {
                    add("-b"); add("/sdcard:/sdcard")
                }
                add("-w"); add("/home/termuxlite")
                add("/bin/bash"); add("-l")
            }.toTypedArray()

            val bridgeToken = TerminalService.getOrCreateBridgeToken(context)
            val env = arrayOf(
                "TERM=xterm-256color",
                "COLORTERM=truecolor",
                "HOME=/home/termuxlite",
                "USER=root",
                "LOGNAME=root",
                "SHELL=/bin/bash",
                "LANG=C.UTF-8",
                "LC_ALL=C.UTF-8",
                "TMPDIR=/tmp",
                "PROOT_TMP_DIR=${tmpDir.absolutePath}",
                "PROOT_NO_SECCOMP=1",
                // Bundled alongside libproot.so in nativeLibraryDir (see app/src/main/jniLibs)
                "PROOT_LOADER=${nativeLibDir.absolutePath}/libproot_loader.so",
                "PROOT_LOADER_32=${nativeLibDir.absolutePath}/libproot_loader32.so",
                "LD_LIBRARY_PATH=${nativeLibDir.absolutePath}",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/home/termuxlite/.local/bin:/home/termuxlite/bin",
                "DEBIAN_FRONTEND=noninteractive",
                "TERMUXLITE_BRIDGE_PORT=${TerminalService.BRIDGE_PORT}",
                "${TerminalService.BRIDGE_TOKEN_ENV}=$bridgeToken",
                "TERMUXLITE_HOME=/home/termuxlite"
            )
            return ShellLaunchSpec(
                execPath = proot.absolutePath,
                args = args,
                cwd = homeDir.absolutePath,
                env = env,
                isLinuxProot = true
            )
        }

        // Fallback shell if PRoot or Debian rootfs is not yet ready
        val sh = listOf("/system/bin/sh", "/bin/sh").firstOrNull { File(it).exists() } ?: "/system/bin/sh"
        val env = arrayOf(
            "TERM=xterm-256color",
            "COLORTERM=truecolor",
            "HOME=${homeDir.absolutePath}",
            "TMPDIR=${tmpDir.absolutePath}",
            "PREFIX=${usrDir.absolutePath}",
            "PATH=${binDir.absolutePath}:${usrDir.absolutePath}/bin:/system/bin:/system/xbin:/vendor/bin",
            "LANG=C.UTF-8",
            "PS1=termuxlite:\\w\\\$ ",
            "TERMUXLITE_BRIDGE_PORT=${TerminalService.BRIDGE_PORT}",
            "${TerminalService.BRIDGE_TOKEN_ENV}=${TerminalService.getOrCreateBridgeToken(context)}",
            "TERMUXLITE_HOME=${homeDir.absolutePath}"
        )
        return ShellLaunchSpec(
            execPath = sh,
            args = arrayOf(sh),
            cwd = homeDir.absolutePath,
            env = env,
            isLinuxProot = false
        )
    }
}

data class ShellLaunchSpec(
    val execPath: String,
    val args: Array<String>,
    val cwd: String,
    val env: Array<String>,
    val isLinuxProot: Boolean
)
