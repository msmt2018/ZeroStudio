package com.zerostudio.idea.git.etc

import com.zerostudio.idea.git.data.entity.RepoEntity
import kotlinx.coroutines.sync.Mutex

@Deprecated("need not this object, only Mutex enough")
class RepoCache(
    val lock:Mutex,
    val data:RepoEntity  //这个对象或许可以删掉
) {
}