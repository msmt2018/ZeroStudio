package com.zerostudio.idea.terminal.runtime.ipc

/**
 * Primitive-only Messenger protocol shared by deployment, terminal runtime and UI processes.
 * PTY payloads are raw bytes; callers must not decode them as UTF-8 before terminal emulation.
 */
object RuntimeIpcProtocol {
    const val MSG_GET_STATUS = 1
    const val MSG_START_DEPLOYMENT = 2
    const val MSG_CANCEL_DEPLOYMENT = 3
    const val MSG_LIST_ROOTFS = 10
    const val MSG_START_SESSION = 11
    const val MSG_STOP_SESSION = 12
    const val MSG_WRITE_SESSION = 13
    const val MSG_RESIZE_SESSION = 14
    const val MSG_SIGNAL_SESSION = 15
    const val MSG_SUBSCRIBE_SESSION = 16
    const val MSG_UNSUBSCRIBE_SESSION = 17
    const val MSG_LIST_BACKENDS = 18
    const val MSG_AUTHORIZE_BACKEND = 19
    const val MSG_EXECUTE_COMMAND = 20
    const val MSG_CANCEL_COMMAND = 21

    const val MSG_STATUS = 100
    const val MSG_RESULT = 101
    const val MSG_ERROR = 102
    const val MSG_SESSION_STATE = 110
    const val MSG_SESSION_OUTPUT = 111
    const val MSG_SESSION_EXITED = 112
    const val MSG_SESSION_TITLE = 113
    const val MSG_SESSION_OUTPUT_GAP = 114
    const val MSG_COMMAND_OUTPUT = 120
    const val MSG_COMMAND_RESULT = 121

    const val KEY_REQUEST_ID = "request_id"
    const val KEY_ACCEPTED = "accepted"
    const val KEY_ERROR_CODE = "error_code"
    const val KEY_ERROR_MESSAGE = "error_message"
    const val KEY_PHASE = "phase"
    const val KEY_TASK_ID = "task_id"
    const val KEY_REVISION = "revision"
    const val KEY_ROOTFS_ID = "rootfs_id"
    const val KEY_ROOTFS_IDS = "rootfs_ids"
    const val KEY_DISTRIBUTION = "distribution"
    const val KEY_RELEASE = "release"
    const val KEY_ARCHITECTURE = "architecture"
    const val KEY_ARCHIVE_URL = "archive_url"
    const val KEY_CHECKSUM_URL = "checksum_url"
    const val KEY_EXPECTED_SHA256 = "expected_sha256"
    const val KEY_INSTALLATION_PATH = "installation_path"
    const val KEY_BACKEND_ID = "backend_id"
    const val KEY_BACKEND_IDS = "backend_ids"
    const val KEY_BACKEND_ROOT_IDS = "backend_root_ids"
    const val KEY_ROOT_ACCESS_CONFIRMED = "root_access_confirmed"
    const val KEY_MESSAGE = "message"
    const val KEY_PROGRESS_COMPLETED_BYTES = "progress_completed_bytes"
    const val KEY_PROGRESS_TOTAL_BYTES = "progress_total_bytes"
    const val KEY_PROGRESS_COMPLETED_STEPS = "progress_completed_steps"
    const val KEY_PROGRESS_TOTAL_STEPS = "progress_total_steps"
    const val KEY_DEPLOYMENT_LOG_LINES = "deployment_log_lines"

    const val KEY_SESSION_ID = "session_id"
    const val KEY_SESSION_BACKEND_ID = "session_backend_id"
    const val KEY_BACKEND_AUTHORIZATION_TOKEN = "backend_authorization_token"
    const val KEY_BACKEND_AUTHORIZATION_EXPIRES_AT = "backend_authorization_expires_at"
    const val KEY_CLIENT_ID = "client_id"
    const val KEY_GUEST_COMMAND = "guest_command"
    const val KEY_EXECUTABLE = "executable"
    const val KEY_WORKING_DIRECTORY = "working_directory"
    const val KEY_ARGUMENTS = "arguments"
    const val KEY_ENVIRONMENT = "environment"
    const val KEY_COLUMNS = "columns"
    const val KEY_ROWS = "rows"
    const val KEY_CELL_WIDTH = "cell_width"
    const val KEY_CELL_HEIGHT = "cell_height"
    const val KEY_INPUT_BYTES = "input_bytes"
    const val KEY_OUTPUT_BYTES = "output_bytes"
    const val KEY_OUTPUT_SEQUENCE = "output_sequence"
    const val KEY_LAST_OUTPUT_SEQUENCE = "last_output_sequence"
    const val KEY_OUTPUT_FIRST_AVAILABLE_SEQUENCE = "output_first_available_sequence"
    const val KEY_SIGNAL = "signal"
    const val KEY_PROCESS_ID = "process_id"
    const val KEY_PROCESS_GROUP_ID = "process_group_id"
    const val KEY_EXIT_CODE = "exit_code"
    const val KEY_COMMAND_ID = "command_id"
    const val KEY_EXECUTION_PHASE = "execution_phase"
    const val KEY_OUTPUT_STREAM = "output_stream"
    const val KEY_TIMESTAMP = "timestamp"
    const val KEY_TIMEOUT_MILLIS = "timeout_millis"
    const val KEY_ENVIRONMENT_INHERIT = "environment_inherit"
    const val KEY_OUTPUT_QUOTA_BYTES = "output_quota_bytes"
    const val KEY_MAX_CONCURRENT_PROCESSES = "max_concurrent_processes"
    const val KEY_MAX_OUTPUT_BYTES = "max_output_bytes"
    const val KEY_MAX_EXECUTION_DURATION_MILLIS = "max_execution_duration_millis"
    const val KEY_MAX_MEMORY_BYTES = "max_memory_bytes"
    const val KEY_CPU_TIME_LIMIT_MILLIS = "cpu_time_limit_millis"
    const val KEY_KILL_PROCESS_TREE = "kill_process_tree"
    const val KEY_STDOUT_BYTES = "stdout_bytes"
    const val KEY_STDERR_BYTES = "stderr_bytes"
    const val KEY_OUTPUT_TRUNCATED = "output_truncated"
    const val KEY_COMPLETED_AT = "completed_at"

    const val ERROR_ENGINE_NOT_CONFIGURED = "ENGINE_NOT_CONFIGURED"
    const val ERROR_INVALID_REQUEST = "INVALID_REQUEST"
    const val ERROR_ROOTFS_NOT_FOUND = "ROOTFS_NOT_FOUND"
    const val ERROR_SERVICE_STOPPING = "SERVICE_STOPPING"
    const val ERROR_SESSION_EXISTS = "SESSION_EXISTS"
    const val ERROR_SESSION_NOT_FOUND = "SESSION_NOT_FOUND"
    const val ERROR_SESSION_NOT_RUNNING = "SESSION_NOT_RUNNING"
    const val ERROR_PTY_START_FAILED = "PTY_START_FAILED"
    const val ERROR_ROOTFS_BUSY = "ROOTFS_BUSY"
    const val ERROR_ROOT_AUTHORIZATION_REQUIRED = "ROOT_AUTHORIZATION_REQUIRED"
    const val ERROR_ROOT_AUTHORIZATION_DENIED = "ROOT_AUTHORIZATION_DENIED"
    const val ERROR_COMMAND_EXECUTION_FAILED = "COMMAND_EXECUTION_FAILED"

    const val MAX_IPC_INPUT_CHUNK_BYTES = 16 * 1024
    const val MAX_IPC_OUTPUT_CHUNK_BYTES = 16 * 1024
}
