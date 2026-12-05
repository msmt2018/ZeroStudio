package com.zerostudio.idea.git.jni


data class SaveBlobRet (
    val code: SaveBlobRetCode = SaveBlobRetCode.SUCCESS,
    val savePath: String="",
)
