package com.zerostudio.idea.qstiles.domain.usecase

import com.zerostudio.idea.qstiles.data.provider.TileIconProvider
import com.zerostudio.idea.qstiles.domain.processor.TileCommandKeywordProcessor
import com.zerostudio.idea.qstiles.domain.scorer.TileIconScorer
import javax.inject.Inject

class GetSuggestedIconsUseCase @Inject constructor(
    private val processor: TileCommandKeywordProcessor,
    private val scorer: TileIconScorer
) {

    operator fun invoke(command: String): List<String> {
        val keywords = processor.extractKeywords(command)

        return scorer
            .scoreIcons(keywords, TileIconProvider.icons)
            .map { it.id }
    }
}