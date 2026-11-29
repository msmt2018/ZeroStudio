package com.zerostudio.idea.settings.data.mapper

import com.zerostudio.idea.settings.data.dto.TranslatorDto
import com.zerostudio.idea.settings.domain.model.Translator

fun TranslatorDto.toTranslator(): Translator {
    return Translator(
        name = name.replace(Regex("""\s*\(.*?\)"""), ""),
        languages = languages.map { it.name },
        avatarAssetPath = avatar
    )
}