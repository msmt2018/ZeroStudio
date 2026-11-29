package com.zerostudio.idea.compose.preview.domain.model

import com.zerostudio.idea.compose.preview.PreviewConfig

data class ParsedPreviewSource(
    val packageName: String,
    val className: String?,
    val previewConfigs: List<PreviewConfig>
)
