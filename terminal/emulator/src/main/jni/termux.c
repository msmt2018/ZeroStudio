#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <time.h>
#include <pthread.h>
#include <limits.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <sys/resource.h>
#include <termios.h>
#include <unistd.h>

#define TERMUX_UNUSED(x) x __attribute__((__unused__))
#ifdef __APPLE__
# define LACKS_PTSNAME_R
#endif

static int throw_runtime_exception(JNIEnv* env, char const* message)
{
    jclass exClass = (*env)->FindClass(env, "java/lang/RuntimeException");
    (*env)->ThrowNew(env, exClass, message);
    return -1;
}

static int create_subprocess(JNIEnv* env,
        char const* cmd,
        char const* cwd,
        char* const argv[],
        char** envp,
        int* pProcessId,
        jint rows,
        jint columns,
        jint cell_width,
        jint cell_height)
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
        int saved_errno = errno;
        close(ptm);
        errno = saved_errno;
        return throw_runtime_exception(env, "Cannot grantpt()/unlockpt()/ptsname_r() on /dev/ptmx");
    }

    // Enable UTF-8 mode and disable flow control to prevent Ctrl+S from locking up the display.
    struct termios tios;
    tcgetattr(ptm, &tios);
    tios.c_iflag |= IUTF8;
    tios.c_iflag &= ~(IXON | IXOFF);
    tcsetattr(ptm, TCSANOW, &tios);

    /** Set initial winsize. */
    struct winsize sz = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns, .ws_xpixel = (unsigned short) (columns * cell_width), .ws_ypixel = (unsigned short) (rows * cell_height)};
    ioctl(ptm, TIOCSWINSZ, &sz);

    pid_t pid = fork();
    if (pid < 0) {
        int saved_errno = errno;
        close(ptm);
        errno = saved_errno;
        return throw_runtime_exception(env, "Fork failed");
    } else if (pid > 0) {
        *pProcessId = (int) pid;
        return ptm;
    } else {
        // Kill the direct PTY child if its owning runtime process dies unexpectedly.
        // The runtime also kills the whole process group during normal teardown.
        if (prctl(PR_SET_PDEATHSIG, SIGKILL) != 0 || getppid() == 1) _exit(127);

        // Clear signals which the Android java process may have blocked:
        sigset_t signals_to_unblock;
        sigfillset(&signals_to_unblock);
        sigprocmask(SIG_UNBLOCK, &signals_to_unblock, 0);

        close(ptm);
        setsid();

        int pts = open(devname, O_RDWR);
        if (pts < 0) exit(-1);

        dup2(pts, 0);
        dup2(pts, 1);
        dup2(pts, 2);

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
        }
        execvp(cmd, argv);
        // Show terminal output about failing exec() call:
        char* error_message;
        if (asprintf(&error_message, "exec(\"%s\")", cmd) == -1) error_message = "exec()";
        perror(error_message);
        _exit(1);
    }
}

JNIEXPORT jint JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_createSubprocess(
        JNIEnv* env,
        jclass TERMUX_UNUSED(clazz),
        jstring cmd,
        jstring cwd,
        jobjectArray args,
        jobjectArray envVars,
        jintArray processIdArray,
        jint rows,
        jint columns,
        jint cell_width,
        jint cell_height)
{
    jsize size = args ? (*env)->GetArrayLength(env, args) : 0;
    char** argv = NULL;
    if (size > 0) {
        argv = (char**) malloc((size + 1) * sizeof(char*));
        if (!argv) return throw_runtime_exception(env, "Couldn't allocate argv array");
        for (int i = 0; i < size; ++i) {
            jstring arg_java_string = (jstring) (*env)->GetObjectArrayElement(env, args, i);
            char const* arg_utf8 = (*env)->GetStringUTFChars(env, arg_java_string, NULL);
            if (!arg_utf8) return throw_runtime_exception(env, "GetStringUTFChars() failed for argv");
            argv[i] = strdup(arg_utf8);
            (*env)->ReleaseStringUTFChars(env, arg_java_string, arg_utf8);
        }
        argv[size] = NULL;
    }

    size = envVars ? (*env)->GetArrayLength(env, envVars) : 0;
    char** envp = NULL;
    if (size > 0) {
        envp = (char**) malloc((size + 1) * sizeof(char *));
        if (!envp) return throw_runtime_exception(env, "malloc() for envp array failed");
        for (int i = 0; i < size; ++i) {
            jstring env_java_string = (jstring) (*env)->GetObjectArrayElement(env, envVars, i);
            char const* env_utf8 = (*env)->GetStringUTFChars(env, env_java_string, 0);
            if (!env_utf8) return throw_runtime_exception(env, "GetStringUTFChars() failed for env");
            envp[i] = strdup(env_utf8);
            (*env)->ReleaseStringUTFChars(env, env_java_string, env_utf8);
        }
        envp[size] = NULL;
    }

    int procId = 0;
    char const* cmd_cwd = (*env)->GetStringUTFChars(env, cwd, NULL);
    char const* cmd_utf8 = (*env)->GetStringUTFChars(env, cmd, NULL);
    int ptm = create_subprocess(env, cmd_utf8, cmd_cwd, argv, envp, &procId, rows, columns, cell_width, cell_height);
    (*env)->ReleaseStringUTFChars(env, cwd, cmd_cwd);
    (*env)->ReleaseStringUTFChars(env, cmd, cmd_utf8);

    if (argv) {
        for (char** tmp = argv; *tmp; ++tmp) free(*tmp);
        free(argv);
    }
    if (envp) {
        for (char** tmp = envp; *tmp; ++tmp) free(*tmp);
        free(envp);
    }

    if ((*env)->ExceptionCheck(env)) {
        if (ptm >= 0) close(ptm);
        if (procId > 0) {
            kill(procId, SIGKILL);
            while (waitpid((pid_t) procId, NULL, 0) < 0 && errno == EINTR) { }
        }
        return ptm;
    }

    int* pProcId = (int*) (*env)->GetPrimitiveArrayCritical(env, processIdArray, NULL);
    if (!pProcId) {
        if (ptm >= 0) close(ptm);
        if (procId > 0) {
            kill(procId, SIGKILL);
            while (waitpid((pid_t) procId, NULL, 0) < 0 && errno == EINTR) { }
        }
        if (!(*env)->ExceptionCheck(env)) {
            throw_runtime_exception(env, "JNI call GetPrimitiveArrayCritical(processIdArray, &isCopy) failed");
        }
        return -1;
    }

    *pProcId = procId;
    (*env)->ReleasePrimitiveArrayCritical(env, processIdArray, pProcId, 0);

    return ptm;
}

JNIEXPORT void JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_setPtyWindowSize(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fd, jint rows, jint cols, jint cell_width, jint cell_height)
{
    struct winsize sz = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) cols, .ws_xpixel = (unsigned short) (cols * cell_width), .ws_ypixel = (unsigned short) (rows * cell_height) };
    ioctl(fd, TIOCSWINSZ, &sz);
}

JNIEXPORT void JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_setPtyUTF8Mode(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fd)
{
    struct termios tios;
    tcgetattr(fd, &tios);
    if ((tios.c_iflag & IUTF8) == 0) {
        tios.c_iflag |= IUTF8;
        tcsetattr(fd, TCSANOW, &tios);
    }
}

JNIEXPORT jint JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_waitFor(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint pid)
{
    int status = 0;
    pid_t result;
    do {
        result = waitpid((pid_t) pid, &status, 0);
    } while (result < 0 && errno == EINTR);
    if (result < 0) return INT_MIN;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return INT_MIN;
}

JNIEXPORT jint JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_readBytes(
        JNIEnv* env, jclass TERMUX_UNUSED(clazz), jint fileDescriptor,
        jbyteArray target, jint length)
{
    if (length < 0) return throw_runtime_exception(env, "Negative PTY read length");
    jsize capacity = (*env)->GetArrayLength(env, target);
    if (length > capacity) return throw_runtime_exception(env, "PTY read length exceeds target array");
    if (length == 0) return 0;
    jbyte* buffer = (jbyte*) malloc((size_t) length);
    if (buffer == NULL) return throw_runtime_exception(env, "Unable to allocate PTY read buffer");
    ssize_t count;
    do {
        count = read(fileDescriptor, buffer, (size_t) length);
    } while (count < 0 && errno == EINTR);
    if (count > 0) (*env)->SetByteArrayRegion(env, target, 0, (jsize) count, buffer);
    free(buffer);
    if (count < 0) return -1;
    return (jint) count;
}

JNIEXPORT jint JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_writeBytes(
        JNIEnv* env, jclass TERMUX_UNUSED(clazz), jint fileDescriptor,
        jbyteArray source, jint offset, jint length)
{
    jsize capacity = (*env)->GetArrayLength(env, source);
    if (offset < 0 || length < 0 || offset > capacity - length)
        return throw_runtime_exception(env, "Invalid PTY write range");
    if (length == 0) return 0;
    jbyte* buffer = (jbyte*) malloc((size_t) length);
    if (buffer == NULL) return throw_runtime_exception(env, "Unable to allocate PTY write buffer");
    (*env)->GetByteArrayRegion(env, source, offset, length, buffer);
    if ((*env)->ExceptionCheck(env)) {
        free(buffer);
        return -1;
    }

    sigset_t sigpipe_set;
    sigset_t previous_set;
    sigset_t pending_set;
    sigemptyset(&sigpipe_set);
    sigaddset(&sigpipe_set, SIGPIPE);
    int mask_result = pthread_sigmask(SIG_BLOCK, &sigpipe_set, &previous_set);
    if (mask_result != 0) {
        free(buffer);
        errno = mask_result;
        return -1;
    }
    sigpending(&pending_set);
    int sigpipe_was_pending = sigismember(&pending_set, SIGPIPE);
    ssize_t count;
    do {
        count = write(fileDescriptor, buffer, (size_t) length);
    } while (count < 0 && errno == EINTR);
    int write_errno = errno;
    if (count < 0 && write_errno == EPIPE && !sigpipe_was_pending) {
        struct timespec zero_timeout = {0, 0};
        while (sigtimedwait(&sigpipe_set, NULL, &zero_timeout) < 0 && errno == EINTR) { }
    }
    pthread_sigmask(SIG_SETMASK, &previous_set, NULL);
    free(buffer);
    if (count < 0) {
        errno = write_errno;
        return -1;
    }
    return (jint) count;
}

JNIEXPORT void JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_close(JNIEnv* TERMUX_UNUSED(env), jclass TERMUX_UNUSED(clazz), jint fileDescriptor)
{
    close(fileDescriptor);
}


static void close_pipe_set(int pipes[3][2]) {
    for (int index = 0; index < 3; ++index) {
        if (pipes[index][0] >= 0) close(pipes[index][0]);
        if (pipes[index][1] >= 0) close(pipes[index][1]);
        pipes[index][0] = -1;
        pipes[index][1] = -1;
    }
}

static char** copy_java_string_array(JNIEnv* env, jobjectArray source) {
    jsize count = source == NULL ? 0 : (*env)->GetArrayLength(env, source);
    char** values = (char**) calloc((size_t) count + 1U, sizeof(char*));
    if (values == NULL) {
        throw_runtime_exception(env, "Unable to allocate native argument array");
        return NULL;
    }
    for (jsize index = 0; index < count; ++index) {
        jstring item = (jstring) (*env)->GetObjectArrayElement(env, source, index);
        if (item == NULL) {
            for (jsize cleanup = 0; cleanup < index; ++cleanup) free(values[cleanup]);
            free(values);
            throw_runtime_exception(env, "Native argument array contains null");
            return NULL;
        }
        const char* utf = (*env)->GetStringUTFChars(env, item, NULL);
        if (utf == NULL) {
            (*env)->DeleteLocalRef(env, item);
            for (jsize cleanup = 0; cleanup < index; ++cleanup) free(values[cleanup]);
            free(values);
            return NULL;
        }
        values[index] = strdup(utf);
        (*env)->ReleaseStringUTFChars(env, item, utf);
        (*env)->DeleteLocalRef(env, item);
        if (values[index] == NULL) {
            for (jsize cleanup = 0; cleanup <= index; ++cleanup) free(values[cleanup]);
            free(values);
            throw_runtime_exception(env, "Unable to copy native argument");
            return NULL;
        }
    }
    return values;
}

static void free_string_array(char** values) {
    if (values == NULL) return;
    for (char** item = values; *item != NULL; ++item) free(*item);
    free(values);
}

/*
 * Starts a non-interactive child in its own process group. The returned
 * descriptors are stdin-write, stdout-read and stderr-read in the parent.
 * The child receives a parent-death signal and never invokes a host shell.
 */
JNIEXPORT jintArray JNICALL Java_com_zerostudio_idea_terminal_terminal_JNI_createPipeSubprocess(
        JNIEnv* env,
        jclass TERMUX_UNUSED(clazz),
        jstring command,
        jstring working_directory,
        jobjectArray arguments,
        jobjectArray environment) {
    if (command == NULL || working_directory == NULL) {
        throw_runtime_exception(env, "Pipe process command and working directory are required");
        return NULL;
    }

    const char* command_utf = (*env)->GetStringUTFChars(env, command, NULL);
    if (command_utf == NULL) return NULL;
    const char* cwd_utf = (*env)->GetStringUTFChars(env, working_directory, NULL);
    if (cwd_utf == NULL) {
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        return NULL;
    }

    char** supplied_args = copy_java_string_array(env, arguments);
    char** supplied_env = copy_java_string_array(env, environment);
    if ((*env)->ExceptionCheck(env) || supplied_args == NULL || supplied_env == NULL) {
        free_string_array(supplied_args);
        free_string_array(supplied_env);
        (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        return NULL;
    }

    size_t argument_count = 0;
    while (supplied_args[argument_count] != NULL) ++argument_count;
    char** argv = (char**) calloc(argument_count + 2U, sizeof(char*));
    if (argv == NULL) {
        free_string_array(supplied_args);
        free_string_array(supplied_env);
        (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        throw_runtime_exception(env, "Unable to allocate pipe process argv");
        return NULL;
    }
    argv[0] = strdup(command_utf);
    for (size_t index = 0; index < argument_count; ++index) argv[index + 1U] = supplied_args[index];
    free(supplied_args);
    if (argv[0] == NULL) {
        free(argv);
        free_string_array(supplied_env);
        (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        throw_runtime_exception(env, "Unable to copy pipe process executable");
        return NULL;
    }

    int pipes[3][2] = {{-1, -1}, {-1, -1}, {-1, -1}};
    for (int index = 0; index < 3; ++index) {
        if (pipe(pipes[index]) != 0) {
            close_pipe_set(pipes);
            free(argv[0]);
            for (size_t item = 1; item <= argument_count; ++item) free(argv[item]);
            free(argv);
            free_string_array(supplied_env);
            (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
            (*env)->ReleaseStringUTFChars(env, command, command_utf);
            throw_runtime_exception(env, "Unable to create command process pipes");
            return NULL;
        }
        fcntl(pipes[index][0], F_SETFD, FD_CLOEXEC);
        fcntl(pipes[index][1], F_SETFD, FD_CLOEXEC);
    }

    pid_t pid = fork();
    if (pid < 0) {
        close_pipe_set(pipes);
        free(argv[0]);
        for (size_t item = 1; item <= argument_count; ++item) free(argv[item]);
        free(argv);
        free_string_array(supplied_env);
        (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        throw_runtime_exception(env, "Unable to fork command process");
        return NULL;
    }

    if (pid == 0) {
        close(pipes[0][1]);
        close(pipes[1][0]);
        close(pipes[2][0]);
        if (prctl(PR_SET_PDEATHSIG, SIGKILL) != 0 || getppid() == 1) _exit(127);
        if (setpgid(0, 0) != 0) _exit(127);
        sigset_t signals_to_unblock;
        sigfillset(&signals_to_unblock);
        sigprocmask(SIG_UNBLOCK, &signals_to_unblock, NULL);
        if (dup2(pipes[0][0], STDIN_FILENO) < 0 ||
            dup2(pipes[1][1], STDOUT_FILENO) < 0 ||
            dup2(pipes[2][1], STDERR_FILENO) < 0) _exit(127);

        int close_range_result = -1;
#ifdef __NR_close_range
        close_range_result = (int) syscall(__NR_close_range, 3U, UINT_MAX, 0U);
#endif
        if (close_range_result != 0) {
            struct rlimit descriptor_limit;
            long max_descriptor = 65536L;
            if (getrlimit(RLIMIT_NOFILE, &descriptor_limit) == 0 &&
                descriptor_limit.rlim_cur != RLIM_INFINITY) {
                max_descriptor = descriptor_limit.rlim_cur > 1048576UL
                    ? 1048576L : (long) descriptor_limit.rlim_cur;
            }
            for (long fd = STDERR_FILENO + 1L; fd < max_descriptor; ++fd) {
                close((int) fd);
            }
        }
        if (chdir(cwd_utf) != 0) _exit(126);
        execve(command_utf, argv, supplied_env);
        _exit(errno == ENOENT ? 127 : 126);
    }

    if (setpgid(pid, pid) != 0 && errno != EACCES && errno != ESRCH) {
        kill(pid, SIGKILL);
        close_pipe_set(pipes);
        free(argv[0]);
        for (size_t item = 1; item <= argument_count; ++item) free(argv[item]);
        free(argv);
        free_string_array(supplied_env);
        (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
        (*env)->ReleaseStringUTFChars(env, command, command_utf);
        throw_runtime_exception(env, "Unable to establish command process group");
        return NULL;
    }
    close(pipes[0][0]);
    close(pipes[1][1]);
    close(pipes[2][1]);
    jint descriptors[4] = {(jint) pid, (jint) pipes[0][1], (jint) pipes[1][0], (jint) pipes[2][0]};
    jintArray result = (*env)->NewIntArray(env, 4);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 4, descriptors);
    if (result == NULL || (*env)->ExceptionCheck(env)) {
        kill(-pid, SIGKILL);
        close(pipes[0][1]);
        close(pipes[1][0]);
        close(pipes[2][0]);
    }
    free(argv[0]);
    for (size_t item = 1; item <= argument_count; ++item) free(argv[item]);
    free(argv);
    free_string_array(supplied_env);
    (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
    (*env)->ReleaseStringUTFChars(env, command, command_utf);
    return result;
}
