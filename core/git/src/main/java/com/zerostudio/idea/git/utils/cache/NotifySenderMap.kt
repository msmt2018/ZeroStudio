package com.zerostudio.idea.git.utils.cache


object NotifySenderMap:CacheStoreImpl(){
    fun genKey(repoId:String, sessionId:String):String {
        return "$repoId-$sessionId"
    }
}
