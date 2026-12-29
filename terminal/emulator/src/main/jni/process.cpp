#include <jni.h>

#include <cerrno>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <fcntl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

namespace {

class ScopedUtfChars final {
public:
    ScopedUtfChars(JNIEnv* env, jstring value) noexcept
        : env_(env), value_(value), chars_(value == nullptr ? nullptr : env->GetStringUTFChars(value, nullptr)) {}

    ~ScopedUtfChars() {
        if (value_ != nullptr && chars_ != nullptr) {
            env_->ReleaseStringUTFChars(value_, chars_);
        }
    }

    ScopedUtfChars(const ScopedUtfChars&) = delete;
    ScopedUtfChars& operator=(const ScopedUtfChars&) = delete;

    const char* get() const noexcept { return chars_; }
    bool valid() const noexcept { return value_ == nullptr || chars_ != nullptr; }

private:
    JNIEnv* env_;
    jstring value_;
    const char* chars_;
};

template <typename T>
class ScopedLocalRef final {
public:
    ScopedLocalRef(JNIEnv* env, T value) noexcept : env_(env), value_(value) {}
    ~ScopedLocalRef() {
        if (value_ != nullptr) env_->DeleteLocalRef(value_);
    }
    ScopedLocalRef(const ScopedLocalRef&) = delete;
    ScopedLocalRef& operator=(const ScopedLocalRef&) = delete;
    T get() const noexcept { return value_; }

private:
    JNIEnv* env_;
    T value_;
};

void throwJava(JNIEnv* env, const char* message) {
    jclass exceptionClass = env->FindClass("java/io/IOException");
    if (exceptionClass == nullptr) return;
    env->ThrowNew(exceptionClass, message);
    env->DeleteLocalRef(exceptionClass);
}

bool readStringArray(JNIEnv* env, jobjectArray source, std::vector<std::string>* destination) {
    destination->clear();
    if (source == nullptr) return true;

    const jsize count = env->GetArrayLength(source);
    destination->reserve(static_cast<size_t>(count));
    for (jsize index = 0; index < count; ++index) {
        ScopedLocalRef<jstring> item(
            env,
            static_cast<jstring>(env->GetObjectArrayElement(source, index))
        );
        if (item.get() == nullptr) {
            if (!env->ExceptionCheck()) throwJava(env, "Process arguments and environment entries must not be null");
            return false;
        }
        ScopedUtfChars chars(env, item.get());
        if (!chars.valid()) return false;
        destination->emplace_back(chars.get());
    }
    return !env->ExceptionCheck();
}

std::vector<char*> toCStringArray(std::vector<std::string>& values) {
    std::vector<char*> result;
    result.reserve(values.size() + 1);
    for (std::string& value : values) result.push_back(value.data());
    result.push_back(nullptr);
    return result;
}

void closeIfOpen(int* descriptor) {
    if (*descriptor >= 0) {
        close(*descriptor);
        *descriptor = -1;
    }
}

void closePipe(int descriptors[2]) {
    closeIfOpen(&descriptors[0]);
    closeIfOpen(&descriptors[1]);
}

void closeAllPipes(int input[2], int output[2], int error[2], int ready[2]) {
    closePipe(input);
    closePipe(output);
    closePipe(error);
    closePipe(ready);
}

void childCloseDescriptors(
    int input[2],
    int output[2],
    int error[2],
    int ready[2]
) {
    close(input[1]);
    close(output[0]);
    close(error[0]);
    close(ready[0]);
}

void childCloseAfterDup(
    int input[2],
    int output[2],
    int error[2],
    int ready[2]
) {
    close(input[0]);
    close(input[1]);
    close(output[0]);
    close(output[1]);
    close(error[0]);
    close(error[1]);
    close(ready[0]);
    close(ready[1]);
}

void parentCloseChildEnds(
    int input[2],
    int output[2],
    int error[2],
    int ready[2]
) {
    close(input[0]);
    input[0] = -1;
    close(output[1]);
    output[1] = -1;
    close(error[1]);
    error[1] = -1;
    close(ready[1]);
    ready[1] = -1;
}

void waitForChild(pid_t pid) {
    int status = 0;
    while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {
    }
}

}  // namespace

extern "C" JNIEXPORT jintArray JNICALL
Java_com_zerostudio_idea_terminal_terminal_ProcessJNI_createPipeSubprocess(
    JNIEnv* env,
    jclass,
    jstring executableValue,
    jstring workingDirectoryValue,
    jobjectArray argumentsValue,
    jobjectArray environmentValue
) {
    ScopedUtfChars executable(env, executableValue);
    ScopedUtfChars workingDirectory(env, workingDirectoryValue);
    if (!executable.valid() || !workingDirectory.valid() ||
        executable.get() == nullptr || executable.get()[0] == '\0') {
        if (!env->ExceptionCheck()) throwJava(env, "Executable and working directory must be valid UTF-8 strings");
        return nullptr;
    }

    std::vector<std::string> arguments;
    std::vector<std::string> environment;
    if (!readStringArray(env, argumentsValue, &arguments) ||
        !readStringArray(env, environmentValue, &environment)) {
        return nullptr;
    }

    if (arguments.empty()) arguments.emplace_back(executable.get());
    std::vector<char*> argv = toCStringArray(arguments);
    std::vector<char*> envp = toCStringArray(environment);

    int inputPipe[2] = {-1, -1};
    int outputPipe[2] = {-1, -1};
    int errorPipe[2] = {-1, -1};
    int readyPipe[2] = {-1, -1};

    if (pipe(inputPipe) != 0 || pipe(outputPipe) != 0 ||
        pipe(errorPipe) != 0 || pipe(readyPipe) != 0) {
        const int error = errno;
        closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
        throwJava(env, std::string("Unable to create command pipes: ").append(strerror(error)).c_str());
        return nullptr;
    }

    const long configuredMaxFd = sysconf(_SC_OPEN_MAX);
    const int closeFdLimit = configuredMaxFd > 0 && configuredMaxFd < 65536
        ? static_cast<int>(configuredMaxFd)
        : 65536;

    const pid_t pid = fork();
    if (pid < 0) {
        const int error = errno;
        closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
        throwJava(env, std::string("Unable to fork command process: ").append(strerror(error)).c_str());
        return nullptr;
    }

    if (pid == 0) {
        childCloseDescriptors(inputPipe, outputPipe, errorPipe, readyPipe);

        if (setsid() < 0) {
            const char failed = 0;
            (void) write(readyPipe[1], &failed, sizeof(failed));
            _exit(126);
        }

        const char ready = 1;
        if (write(readyPipe[1], &ready, sizeof(ready)) != sizeof(ready)) _exit(126);
        close(readyPipe[1]);

        if (dup2(inputPipe[0], STDIN_FILENO) < 0 ||
            dup2(outputPipe[1], STDOUT_FILENO) < 0 ||
            dup2(errorPipe[1], STDERR_FILENO) < 0) {
            dprintf(STDERR_FILENO, "dup2 failed: %s\n", strerror(errno));
            _exit(126);
        }

        childCloseAfterDup(inputPipe, outputPipe, errorPipe, readyPipe);
        for (int descriptor = STDERR_FILENO + 1; descriptor < closeFdLimit; ++descriptor) {
            close(descriptor);
        }

        if (chdir(workingDirectory.get()) != 0) {
            dprintf(STDERR_FILENO, "chdir(%s) failed: %s\n", workingDirectory.get(), strerror(errno));
            _exit(126);
        }

        clearenv();
        for (char** entry = envp.data(); *entry != nullptr; ++entry) {
            char* separator = strchr(*entry, '=');
            if (separator == nullptr || separator == *entry) continue;
            *separator = '\0';
            setenv(*entry, separator + 1, 1);
            *separator = '=';
        }

        execvp(executable.get(), argv.data());
        dprintf(STDERR_FILENO, "execvp(%s) failed: %s\n", executable.get(), strerror(errno));
        _exit(127);
    }

    parentCloseChildEnds(inputPipe, outputPipe, errorPipe, readyPipe);

    char ready = 0;
    ssize_t readyCount;
    do {
        readyCount = read(readyPipe[0], &ready, sizeof(ready));
    } while (readyCount < 0 && errno == EINTR);
    closeIfOpen(&readyPipe[0]);

    if (readyCount != sizeof(ready) || ready != 1) {
        const int error = errno;
        closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
        kill(-pid, SIGKILL);
        waitForChild(pid);
        throwJava(
            env,
            std::string("Command process failed to establish its process group: ").append(strerror(error)).c_str()
        );
        return nullptr;
    }

    jint values[5] = {
        static_cast<jint>(pid),
        static_cast<jint>(pid),
        static_cast<jint>(inputPipe[1]),
        static_cast<jint>(outputPipe[0]),
        static_cast<jint>(errorPipe[0])
    };

    jintArray result = env->NewIntArray(5);
    if (result == nullptr) {
        closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
        kill(-pid, SIGKILL);
        waitForChild(pid);
        return nullptr;
    }

    env->SetIntArrayRegion(result, 0, 5, values);
    if (env->ExceptionCheck()) {
        env->DeleteLocalRef(result);
        closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
        kill(-pid, SIGKILL);
        waitForChild(pid);
        return nullptr;
    }

    inputPipe[1] = -1;
    outputPipe[0] = -1;
    errorPipe[0] = -1;
    closeAllPipes(inputPipe, outputPipe, errorPipe, readyPipe);
    return result;
}
