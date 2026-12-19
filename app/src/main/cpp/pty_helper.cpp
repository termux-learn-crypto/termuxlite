#include <jni.h>
#include <unistd.h>
#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <termios.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <signal.h>
#include <pty.h>
#include <android/log.h>
#include <vector>
#include <string>

#include <mutex>
#include <unordered_map>
#include <cstdint>

#define LOG_TAG "TermuxLitePTY"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
struct PidState {
    uint64_t gen = 0;
    bool claimed = false; // true once a caller owns reaping
};

std::mutex g_pidMutex;
std::unordered_map<pid_t, PidState> g_pidStates;
uint64_t g_pidGenCounter = 0;

uint64_t registerPid(pid_t pid) {
    std::lock_guard<std::mutex> lock(g_pidMutex);
    uint64_t gen = ++g_pidGenCounter;
    // Always register fresh state for this spawn; replace any stale record.
    g_pidStates[pid] = PidState{gen, false};
    return gen;
}

bool claimReap(pid_t pid, uint64_t &outGen) {
    std::lock_guard<std::mutex> lock(g_pidMutex);
    auto it = g_pidStates.find(pid);
    if (it == g_pidStates.end()) return false;      // missing / already erased
    if (it->second.claimed) return false;           // already claimed/reaped
    it->second.claimed = true;
    outGen = it->second.gen;
    return true;
}

void finishReap(pid_t pid, uint64_t gen) {
    std::lock_guard<std::mutex> lock(g_pidMutex);
    auto it = g_pidStates.find(pid);
    if (it == g_pidStates.end()) return;
    // Erase only if this is the same lifecycle record (guards against PID reuse/re-registration).
    if (it->second.gen == gen) {
        g_pidStates.erase(it);
    }
}
} // namespace

extern "C" {

JNIEXPORT jintArray JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_createSubprocess(
        JNIEnv *env,
        jobject /* thiz */,
        jstring jExecPath,
        jobjectArray jArgs,
        jstring jCwd,
        jobjectArray jEnvVars,
        jint rows,
        jint cols) {

    if (jExecPath == nullptr) {
        LOGE("createSubprocess: execPath is null");
        return nullptr;
    }

    const char *execPathRaw = env->GetStringUTFChars(jExecPath, nullptr);
    if (execPathRaw == nullptr) return nullptr;
    std::string execPath(execPathRaw);
    env->ReleaseStringUTFChars(jExecPath, execPathRaw);

    std::string cwd;
    if (jCwd != nullptr) {
        const char *cwdRaw = env->GetStringUTFChars(jCwd, nullptr);
        if (cwdRaw != nullptr) {
            cwd = cwdRaw;
            env->ReleaseStringUTFChars(jCwd, cwdRaw);
        }
    }

    // Collect argv before fork() to avoid JNI calls in child process
    std::vector<std::string> argStrings;
    if (jArgs != nullptr) {
        jsize argCount = env->GetArrayLength(jArgs);
        for (jsize i = 0; i < argCount; i++) {
            auto jArg = static_cast<jstring>(env->GetObjectArrayElement(jArgs, i));
            if (jArg != nullptr) {
                const char *argRaw = env->GetStringUTFChars(jArg, nullptr);
                if (argRaw != nullptr) {
                    argStrings.emplace_back(argRaw);
                    env->ReleaseStringUTFChars(jArg, argRaw);
                }
                env->DeleteLocalRef(jArg);
            }
        }
    } else {
        argStrings.push_back(execPath);
    }

    // Collect envp before fork()
    std::vector<std::string> envStrings;
    if (jEnvVars != nullptr) {
        jsize envCount = env->GetArrayLength(jEnvVars);
        for (jsize i = 0; i < envCount; i++) {
            auto jVar = static_cast<jstring>(env->GetObjectArrayElement(jEnvVars, i));
            if (jVar != nullptr) {
                const char *varRaw = env->GetStringUTFChars(jVar, nullptr);
                if (varRaw != nullptr) {
                    envStrings.emplace_back(varRaw);
                    env->ReleaseStringUTFChars(jVar, varRaw);
                }
                env->DeleteLocalRef(jVar);
            }
        }
    }

    // Build argv/envp pointer arrays BEFORE fork() (no heap allocations in child).
    std::vector<char *> argvPtrs;
    argvPtrs.reserve(argStrings.size() + 1);
    for (auto &s : argStrings) {
        argvPtrs.push_back(const_cast<char *>(s.c_str()));
    }
    argvPtrs.push_back(nullptr);

    std::vector<char *> envPtrs;
    envPtrs.reserve(envStrings.size() + 1);
    for (auto &s : envStrings) {
        envPtrs.push_back(const_cast<char *>(s.c_str()));
    }
    envPtrs.push_back(nullptr);

    const char *execPathC = execPath.c_str();
    const char *cwdC = cwd.empty() ? nullptr : cwd.c_str();
    char *const *argvP = argvPtrs.data();
    char *const *envpP = envPtrs.data();
    const bool hasEnv = !envStrings.empty();

    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);

    int masterFd = -1;
    pid_t pid = forkpty(&masterFd, nullptr, nullptr, &ws);

    if (pid < 0) {
        LOGE("forkpty failed: %s", strerror(errno));
        return nullptr;
    }

    if (pid == 0) {
        // Child process: ONLY async-signal-safe / POSIX operations here.
        // No heap allocations, no JNI, no C++ object construction, no stdio.
        sigset_t signals_to_unblock;
        sigfillset(&signals_to_unblock);
        sigprocmask(SIG_UNBLOCK, &signals_to_unblock, nullptr);

        if (cwdC != nullptr) {
            if (chdir(cwdC) != 0) {
                _exit(127);
            }
        }

        struct termios tios;
        if (tcgetattr(STDIN_FILENO, &tios) == 0) {
            tios.c_iflag |= IUTF8;
            tcsetattr(STDIN_FILENO, TCSANOW, &tios);
        }

        if (hasEnv) {
            execve(execPathC, argvP, envpP);
        } else {
            execvp(execPathC, argvP);
        }

        _exit(127);
    }

    // Parent process: register fresh lifecycle state for this spawn.
    uint64_t pidGen = registerPid(pid);

    int flags = fcntl(masterFd, F_GETFD, 0);
    if (flags >= 0) {
        fcntl(masterFd, F_SETFD, flags | FD_CLOEXEC);
    }

    jintArray result = env->NewIntArray(2);
    if (result == nullptr) {
        close(masterFd);
        // Claim and reap this PID safely (no stale/recycled PID risk).
        uint64_t claimGen = 0;
        if (claimReap(pid, claimGen)) {
            kill(pid, SIGKILL);
            int status = 0;
            pid_t ret;
            do {
                ret = waitpid(pid, &status, 0);
            } while (ret < 0 && errno == EINTR);
            finishReap(pid, claimGen);
        } else {
            // If another path already claimed, ensure our fresh record isn't left behind.
            finishReap(pid, pidGen);
        }
        return nullptr;
    }
    jint pair[2] = { static_cast<jint>(masterFd), static_cast<jint>(pid) };
    env->SetIntArrayRegion(result, 0, 2, pair);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_readFromFd(
        JNIEnv *env,
        jobject /* thiz */,
        jint fd,
        jint maxBytes) {
    if (fd < 0 || maxBytes <= 0) return nullptr;

    std::vector<char> buf(static_cast<size_t>(maxBytes));
    ssize_t n = -1;
    do {
        n = read(fd, buf.data(), buf.size());
    } while (n < 0 && errno == EINTR);

    if (n <= 0) {
        return nullptr;
    }

    jbyteArray out = env->NewByteArray(static_cast<jsize>(n));
    if (out != nullptr) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(n), reinterpret_cast<const jbyte *>(buf.data()));
    }
    return out;
}

JNIEXPORT jint JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_writeToFd(
        JNIEnv *env,
        jobject /* thiz */,
        jint fd,
        jbyteArray data) {
    if (fd < 0 || data == nullptr) return -1;

    jsize len = env->GetArrayLength(data);
    if (len == 0) return 0;

    jbyte *bytes = env->GetByteArrayElements(data, nullptr);
    if (bytes == nullptr) return -1;

    ssize_t totalWritten = 0;
    const char *ptr = reinterpret_cast<const char *>(bytes);
    while (totalWritten < len) {
        ssize_t written = write(fd, ptr + totalWritten, static_cast<size_t>(len - totalWritten));
        if (written < 0) {
            if (errno == EINTR) continue;
            LOGE("writeToFd error: %s", strerror(errno));
            totalWritten = -1;
            break;
        }
        totalWritten += written;
    }

    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    return static_cast<jint>(totalWritten);
}

JNIEXPORT void JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_setPtyWindowSize(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jint fd,
        jint rows,
        jint cols) {
    if (fd < 0) return;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    if (ioctl(fd, TIOCSWINSZ, &ws) < 0) {
        LOGE("TIOCSWINSZ failed: %s", strerror(errno));
    }
}

JNIEXPORT jint JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_sendSignal(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jint pid,
        jint signal) {
    if (pid <= 0) return -1;
    // Send to process group first, fallback to pid
    if (kill(-pid, signal) == 0) return 0;
    return kill(pid, signal);
}

JNIEXPORT jint JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_waitForProcess(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jint pid) {
    if (pid <= 0) return -1;
    uint64_t gen = 0;
    if (!claimReap(static_cast<pid_t>(pid), gen)) {
        return -1; // missing/already reaped by another caller
    }
    int status = 0;
    pid_t ret;
    do {
        ret = waitpid(static_cast<pid_t>(pid), &status, 0);
    } while (ret < 0 && errno == EINTR);

    // Erase lifecycle record after waitpid completes (PID/generation identity checked).
    finishReap(static_cast<pid_t>(pid), gen);

    if (ret < 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return 0;
}

JNIEXPORT void JNICALL
Java_com_termuxlite_app_terminal_PtyBridge_closeAndWait(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jint fd,
        jint pid) {
    if (fd >= 0) {
        close(fd);
    }
    if (pid > 0) {
        uint64_t gen = 0;
        if (!claimReap(static_cast<pid_t>(pid), gen)) {
            return; // missing/already reaped by another caller
        }
        kill(-pid, SIGHUP);
        kill(pid, SIGHUP);
        int status = 0;
        bool done = false;
        for (int attempt = 0; attempt < 5; attempt++) {
            pid_t res = waitpid(static_cast<pid_t>(pid), &status, WNOHANG);
            if (res == static_cast<pid_t>(pid)) { done = true; break; }
            if (res < 0) {
                if (errno == EINTR) { attempt--; continue; }
                done = true; // ECHILD or other error: do not act on recycled PID
                break;
            }
            usleep(20000);
        }
        if (!done) {
            kill(-pid, SIGKILL);
            kill(pid, SIGKILL);
            pid_t ret;
            do {
                ret = waitpid(static_cast<pid_t>(pid), &status, 0);
            } while (ret < 0 && errno == EINTR);
        }
        // Erase lifecycle record after waitpid completes (generation-checked).
        finishReap(static_cast<pid_t>(pid), gen);
    }
}

} // extern "C"
