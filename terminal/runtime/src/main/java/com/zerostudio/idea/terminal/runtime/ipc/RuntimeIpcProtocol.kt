package com.zerostudio.idea.terminal.runtime.ipc

/**
 * Messenger protocol shared by the deployment and terminal runtime processes.
 *
 * Bundle payloads intentionally use primitive values so the protocol does not
 * depend on app/UI classes or process-local Kotlin objects.
 */
object RuntimeIpcProtocol {
    const val MSG_GET_STATUS = 1
    const val MSG_START_DEPLOYMENT = 2
    const val MSG_CANCEL_DEPLOYMENT = 3
    const val MSG_LIST_ROOTFS = 10
    const val MSG_START_SESSION = 11
    const val MSG_STOP_SESSION = 12

    const val MSG_STATUS = 100
    const val MSG_RESULT = 101
    const val MSG_ERROR = 102

    const val KEY_REQUEST_ID = "request_id"
    const val KEY_ACCEPTED = "accepted"
    const val KEY_ERROR_CODE = "error_code"
    const val KEY_ERROR_MESSAGE = "error_message"
    const val KEY_PHASE = "phase"
    const val KEY_TASK_ID = "task_id"
    const val KEY_REVISION = "revision"
    const val KEY_ROOTFS_ID = "rootfs_id"
    const val KEY_ROOTFS_IDS = "rootfs_ids"

    const val ERROR_ENGINE_NOT_CONFIGURED = "ENGINE_NOT_CONFIGURED"
    const val ERROR_INVALID_REQUEST = "INVALID_REQUEST"
    const val ERROR_ROOTFS_NOT_FOUND = "ROOTFS_NOT_FOUND"
    const val ERROR_SERVICE_STOPPING = "SERVICE_STOPPING"
}
