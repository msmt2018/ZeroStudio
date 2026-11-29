package com.zerostudio.idea.shell.otg_adb_shell.domain.repository

import com.zerostudio.idea.adblib.AdbConnection
import com.zerostudio.idea.shell.common.domain.model.OutputLine
import kotlinx.coroutines.flow.Flow

interface OtgRepository {
    fun searchDevices()
    fun disconnect()
    fun unRegister()
    fun runOtgCommand(command: String): Flow<OutputLine>
    fun stopCommand()
    
    // Added for file browser support
    fun isConnected(): Boolean
    fun getAdbConnection(): AdbConnection?
}