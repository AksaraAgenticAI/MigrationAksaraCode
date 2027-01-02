#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#define TERMUX_UNUSED(x) x __attribute__((__unused__))

/* Exported provenance marker retained by native linking/stripping.
 * CI rejects the old dependency-provided PTY library if selected by packaging. */
JNIEXPORT const char* aksara_termux_provenance(void)
{
    return "AKSARA_LOCAL_TERMUX_PTY_MASTER_REPAIR_V1";
}
#ifdef __APPLE__
# define LACKS_PTSNAME_R
#endif

static int throw_runtime_exception(JNIEnv* env, char const* message)
{
    jclass exClass = (*env)->FindClass(env, "java/lang/RuntimeException");
    if (exClass != NULL) (*env)->ThrowNew(env, exClass, message);
    return -1;
}

static int create_subprocess(JNIEnv* env,
        char const* cmd,
        char const* cwd,
        char* const argv[],
        char** envp,
        int* pProcessId,
        jint rows,
        jint columns)
{
    int ptm = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (ptm < 0) return throw_runtime_exception(env, "Cannot open /dev/ptmx");

#ifdef LACKS_PTSNAME_R
    char* devname;
#else
    char devname[64];
#endif
    if (grantpt(ptm) || unlockpt(ptm) ||
#ifdef LACKS_PTSNAME_R
            (devname = ptsname(ptm)) == NULL
#else
            ptsname_r(ptm, devname, sizeof(devname))
#endif
       ) {
        close(ptm);
        return throw_runtime_exception(env, "Cannot grantpt()/unlockpt()/ptsname_r() on /dev/ptmx");
    }

    // Enable UTF-8 mode and disable flow control to prevent Ctrl+S from locking up the display.
    struct termios tios;
    if (tcgetattr(ptm, &tios) != 0) {
        close(ptm);
        return throw_runtime_exception(env, "Cannot read PTY termios");
    }
    tios.c_iflag |= IUTF8;
    tios.c_iflag &= ~(IXON | IXOFF);
    if (tcsetattr(ptm, TCSANOW, &tios) != 0) {
        close(ptm);
        return throw_runtime_exception(env, "Cannot configure PTY termios");
    }

    /** Set initial winsize. */
    struct winsize sz = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns };
    ioctl(ptm, TIOCSWINSZ, &sz);

    pid_t pid = fork();
    if (pid < 0) {
        close(ptm);
        return throw_runtime_exception(env, "Fork failed");
    } else if (pid > 0) {
        *pProcessId = (int) pid;
        return ptm;
    } else {
        // Clear signals which the Android java process may have blocked:
        sigset_t signals_to_unblock;
        sigfillset(&signals_to_unblock);
        sigprocmask(SIG_UNBLOCK, &signals_to_unblock, 0);
        // And those it ignores: a program keeps what its parent ignored. The Android zygote ignores SIGHUP, so programs
        // would outlive their closed terminal and a shell could not even set a trap for it.
        for (int sig = 1; sig < NSIG; ++sig) signal(sig, SIG_DFL);

        close(ptm);
        if (setsid() < 0) _exit(126);

        int pts = open(devname, O_RDWR);
        if (pts < 0) _exit(126);

        if (dup2(pts, 0) < 0 || dup2(pts, 1) < 0 || dup2(pts, 2) < 0) _exit(126);

        DIR* self_dir = opendir("/proc/self/fd");
        if (self_dir != NULL) {
            int self_dir_fd = dirfd(self_dir);
            struct dirent* entry;
            while ((entry = readdir(self_dir)) != NULL) {
                int fd = atoi(entry->d_name);
                if (fd > 2 && fd != self_dir_fd) close(fd);
            }
            closedir(self_dir);
        }

        clearenv();
        if (envp) for (; *envp; ++envp) putenv(*envp);

        if (chdir(cwd) != 0) {
            char* error_message;
            // No need to free asprintf()-allocated memory since doing execvp() or exit() below.
            if (asprintf(&error_message, "chdir(\"%s\")", cwd) == -1) error_message = "chdir()";
            perror(error_message);
            fflush(stderr);
            _exit(126);
        }
        execvp(cmd, argv);
        // Show terminal output about failing exec() call:
        char* error_message;
        if (asprintf(&error_message, "exec(\"%s\")", cmd) == -1) error_message = "exec()";
        perror(error_message);
        _exit(1);
    }
}

JNIEXPORT jint JNICALL Java_com_termux_terminal_JNI_createSubprocess(
        JNIEnv* env,
        jclass TERMUX_UNUSED(clazz),
        jstring cmd,
        jstring cwd,
        jobjectArray args,
        jobjectArray envVars,
        jintArray processIdArray,
        jint rows,
        jint columns)
{
    char** argv = NULL;
    char** envp = NULL;
    const char* cmd_cwd = NULL;
    const char* cmd_utf8 = NULL;
    int procId = 0;
    int ptm = -1;
    const char* error = "Cannot prepare subprocess arguments";
    if (!cmd || !cwd || !args || !processIdArray ||
        (*env)->GetArrayLength(env, args) == 0 ||
        (*env)->GetArrayLength(env, processIdArray) < 1) goto cleanup;
    jsize argc = (*env)->GetArrayLength(env, args);
    jsize envc = envVars ? (*env)->GetArrayLength(env, envVars) : 0;
    argv = calloc((size_t)argc + 1, sizeof(char*));
    envp = calloc((size_t)envc + 1, sizeof(char*));
    if (!argv || !envp) goto cleanup;
    for (int pass = 0; pass < 2; ++pass) {
        jobjectArray array = pass == 0 ? args : envVars;
        char** out = pass == 0 ? argv : envp;
        jsize count = pass == 0 ? argc : envc;
        for (jsize i = 0; i < count; ++i) {
            jstring value = (jstring)(*env)->GetObjectArrayElement(env, array, i);
            if (!value || (*env)->ExceptionCheck(env)) goto cleanup;
            const char* utf = (*env)->GetStringUTFChars(env, value, NULL);
            if (utf) {
                out[i] = strdup(utf);
                (*env)->ReleaseStringUTFChars(env, value, utf);
            }
            (*env)->DeleteLocalRef(env, value);
            if (!out[i]) goto cleanup;
        }
    }
    cmd_cwd = (*env)->GetStringUTFChars(env, cwd, NULL);
    if (!cmd_cwd) goto cleanup;
    cmd_utf8 = (*env)->GetStringUTFChars(env, cmd, NULL);
    if (!cmd_utf8) goto cleanup;
    ptm = create_subprocess(env, cmd_utf8, cmd_cwd, argv, envp, &procId, rows, columns);
    if (ptm < 0) goto cleanup;
    (*env)->SetIntArrayRegion(env, processIdArray, 0, 1, &procId);
    if ((*env)->ExceptionCheck(env)) {
        close(ptm);
        kill(procId, SIGKILL);
        while (waitpid(procId, NULL, 0) < 0 && errno == EINTR) {}
        ptm = -1;
    }
cleanup:
    if (cmd_utf8) (*env)->ReleaseStringUTFChars(env, cmd, cmd_utf8);
    if (cmd_cwd) (*env)->ReleaseStringUTFChars(env, cwd, cmd_cwd);
    if (argv) {
        for (char** p = argv; *p; ++p) free(*p);
        free(argv);
    }
    if (envp) {
        for (char** p = envp; *p; ++p) free(*p);
        free(envp);
    }
    if (ptm < 0 && !(*env)->ExceptionCheck(env)) return throw_runtime_exception(env, error);
    return ptm;
}

JNIEXPORT void JNICALL Java_com_termux_terminal_JNI_setPtyWindowSize(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fd, jint rows, jint cols)
{
    struct winsize sz = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) cols };
    ioctl(fd, TIOCSWINSZ, &sz);
}

JNIEXPORT void JNICALL Java_com_termux_terminal_JNI_setPtyUTF8Mode(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fd)
{
    struct termios tios;
    if (tcgetattr(fd, &tios) != 0) return;
    if ((tios.c_iflag & IUTF8) == 0) {
        tios.c_iflag |= IUTF8;
        tcsetattr(fd, TCSANOW, &tios);
    }
}

JNIEXPORT jint JNICALL Java_com_termux_terminal_JNI_waitFor(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint pid)
{
    int status = 0;
    if (pid <= 0) return -1;
    pid_t result;
    do { result = waitpid(pid, &status, 0); } while (result < 0 && errno == EINTR);
    if (result != pid) return -1;
    if (WIFEXITED(status)) {
        return WEXITSTATUS(status);
    } else if (WIFSIGNALED(status)) {
        return -WTERMSIG(status);
    } else {
        // Should never happen - waitpid(2) says "One of the first three macros will evaluate to a non-zero (true) value".
        return 0;
    }
}

JNIEXPORT void JNICALL Java_com_termux_terminal_JNI_close(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fileDescriptor)
{
    close(fileDescriptor);
}
