package com.termuxlite.app.linux

import android.content.Context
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

    // Required Linux environment directories under /data/data/com.termuxlite.app/files/
    val filesDir: File = context.filesDir
    val usrDir: File = File(filesDir, "usr")
    val homeDir: File = File(filesDir, "home")
    val tmpDir: File = File(filesDir, "tmp")
    val varDir: File = File(filesDir, "var")
    val rootfsDir: File = File(usrDir, "var/lib/rootfs/debian-arm64")
    val bootstrapMarker: File = File(varDir, ".debian_bootstrap_complete")
    val nativeLibDir: File = File(context.applicationInfo.nativeLibraryDir)

    fun ensureBaseDirectories() {
        listOf(usrDir, homeDir, tmpDir, varDir, rootfsDir, File(usrDir, "bin")).forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
        }
    }

    fun isBootstrapped(): Boolean {
        return bootstrapMarker.exists() && File(rootfsDir, "bin/bash").exists()
    }

    fun findProotBinary(): File? {
        // Primary: APK nativeLibraryDir (W^X / SELinux executable on Android 10+)
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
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

        if (proot != null && isBootstrapped() && bashInRootfs.exists()) {
            val args = arrayOf(
                proot.absolutePath,
                "--link2symlink",
                "-0",
                "-r", rootfsDir.absolutePath,
                "-b", "/dev",
                "-b", "/proc",
                "-b", "/sys",
                "-b", "${homeDir.absolutePath}:/home/termuxlite",
                "-b", "${tmpDir.absolutePath}:/tmp",
                "-w", "/home/termuxlite",
                "/bin/bash", "-l"
            )
            val env = arrayOf(
                "TERM=xterm-256color",
                "COLORTERM=truecolor",
                "HOME=/home/termuxlite",
                "USER=root",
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
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "DEBIAN_FRONTEND=noninteractive"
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
            "PATH=${usrDir.absolutePath}/bin:/system/bin:/system/xbin:/vendor/bin",
            "LANG=C.UTF-8",
            "PS1=termuxlite:\\w\\\$ "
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
