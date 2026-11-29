package com.zerostudio.idea.repository.dependencies.models.datas

import com.zerostudio.idea.repository.dependencies.models.enums.*
import com.zerostudio.idea.repository.dependencies.models.interfaces.*

/** 对应 TOML 文件中 <code>[plugins]</code> 块的单项定义。 */
data class CatalogPlugin(
    val alias: String,
    val id: String,
    val versionRef: String?,
    val versionLiteral: String? = null,
    val textRange: TextRange? = null,
)
