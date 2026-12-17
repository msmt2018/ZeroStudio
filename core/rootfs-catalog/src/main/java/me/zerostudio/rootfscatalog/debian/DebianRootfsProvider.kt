package me.zerostudio.rootfscatalog.debian

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsSource
import java.net.URI

interface DebianRootfsProvider {
    val source: RootfsSource
    fun parse(uri: URI, lastModified: String? = null, sizeBytes: Long? = null): RootfsCatalogEntry?
}
