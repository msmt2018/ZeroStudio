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
    if ((*env)->ExceptionCheck(env)) return -1;
    jclass exClass = (*env)->FindClass(env, "java/lang/RuntimeException");
    if (exClass == NULL || (*env)->ExceptionCheck(env)) return -1;
    (*env)->ThrowNew(env, exClass, message);
    (*env)->DeleteLocalRef(env, exClass);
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
    if (tcgetattr(ptm, &tios) == 0) {
        tios.c_iflag |= IUTF8;
        tios.c_iflag &= ~(IXON | IXOFF);
        tcsetattr(ptm, TCSANOW, &tios);
    }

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
        if (setsid() < 0) _exit(127);

        int pts = open(devname, O_RDWR);
        if (pts < 0) _exit(127);

        for (int target_fd = STDIN_FILENO; target_fd <= STDERR_FILENO; ++target_fd) {
            if (pts != target_fd && dup2(pts, target_fd) < 0) {
                if (pts > STDERR_FILENO) close(pts);
                _exit(127);
            }
        }
        if (pts > STDERR_FILENO) close(pts);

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

static char** copy_java_string_array(JNIEnv* env, jobjectArray source);
static void free_string_array(char** values);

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
    if (cmd == NULL || cwd == NULL || args == NULL || processIdArray == NULL) {
        throw_runtime_exception(env, "PTY command, working directory, argv and process ID array are required");
        return -1;
    }
    if ((*env)->GetArrayLength(env, args) < 1) {
        throw_runtime_exception(env, "PTY argv must contain argv[0]");
        return -1;
    }
    if ((*env)->GetArrayLength(env, processIdArray) < 1) {
        throw_runtime_exception(env, "PTY process ID array must contain at least one element");
        return -1;
    }

    char** argv = copy_java_string_array(env, args);
    if (argv == NULL || (*env)->ExceptionCheck(env)) {
        free_string_array(argv);
        return -1;
    }

    char** envp = copy_java_string_array(env, envVars);
    if (envp == NULL || (*env)->ExceptionCheck(env)) {
        free_string_array(argv);
        free_string_array(envp);
        return -1;
    }

    const char* cwd_utf = (*env)->GetStringUTFChars(env, cwd, NULL);
    if (cwd_utf == NULL) {
        free_string_array(argv);
        free_string_array(envp);
        return -1;
    }

    const char* cmd_utf = (*env)->GetStringUTFChars(env, cmd, NULL);
    if (cmd_utf == NULL) {
        (*env)->ReleaseStringUTFChars(env, cwd, cwd_utf);
        free_string_array(argv);
        free_string_array(envp);
        return -1;
    }

    int procId = 0;
    int ptm = create_subprocess(
            env, cmd_utf, cwd_utf, argv, envp, &procId,
            rows, columns, cell_width, cell_height);

    (*env)->ReleaseStringUTFChars(env, cmd, cmd_utf);
    (*env)->ReleaseStringUTFChars(env, cwd, cwd_utf);
    free_string_array(argv);
    free_string_array(envp);

    if ((*env)->ExceptionCheck(env) || ptm < 0 || procId <= 0) {
        if (ptm >= 0) close(ptm);
        if (procId > 0) {
            kill(procId, SIGKILL);
            while (waitpid((pid_t) procId, NULL, 0) < 0 && errno == EINTR) { }
        }
        if (!(*env)->ExceptionCheck(env)) {
            throw_runtime_exception(env, "Unable to create PTY subprocess");
        }
        return -1;
    }

    int* process_id = (int*) (*env)->GetPrimitiveArrayCritical(env, processIdArray, NULL);
    if (process_id == NULL) {
        close(ptm);
        kill(procId, SIGKILL);
        while (waitpid((pid_t) procId, NULL, 0) < 0 && errno == EINTR) { }
        if (!(*env)->ExceptionCheck(env)) {
            throw_runtime_exception(env, "Unable to access PTY process ID array");
        }
        return -1;
    }

    process_id[0] = procId;
    (*env)->ReleasePrimitiveArrayCritical(env, processIdArray, process_id, 0);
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
    // Keep the Java-side exit-status contract bounded: Integer.MIN_VALUE cannot
    // be safely negated when the terminal handler renders a signal description.
    if (result < 0) return 255;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return 255;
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

static void free_pipe_argv(char** values, size_t argument_count) {
    if (values == NULL) return;
    for (size_t index = 0; index <= argument_count; ++index) free(values[index]);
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
        free_pipe_argv(argv, argument_count);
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
            free_pipe_argv(argv, argument_count);
            free_string_array(supplied_env);
            (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
            (*env)->ReleaseStringUTFChars(env, command, command_utf);
            throw_runtime_exception(env, "Unable to create command process pipes");
            return NULL;
        }
        if (fcntl(pipes[index][0], F_SETFD, FD_CLOEXEC) < 0 ||
            fcntl(pipes[index][1], F_SETFD, FD_CLOEXEC) < 0) {
            close_pipe_set(pipes);
            free_pipe_argv(argv, argument_count);
            free_string_array(supplied_env);
            (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
            (*env)->ReleaseStringUTFChars(env, command, command_utf);
            throw_runtime_exception(env, "Unable to configure command process pipe descriptors");
            return NULL;
        }
    }

    pid_t pid = fork();
    if (pid < 0) {
        close_pipe_set(pipes);
        free_pipe_argv(argv, argument_count);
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
        while (waitpid(pid, NULL, 0) < 0 && errno == EINTR) { }
        close_pipe_set(pipes);
        free_pipe_argv(argv, argument_count);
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
        while (waitpid(pid, NULL, 0) < 0 && errno == EINTR) { }
        close(pipes[0][1]);
        close(pipes[1][0]);
        close(pipes[2][0]);
    }
    free_pipe_argv(argv, argument_count);
    free_string_array(supplied_env);
    (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
    (*env)->ReleaseStringUTFChars(env, command, command_utf);
    return result;
}
