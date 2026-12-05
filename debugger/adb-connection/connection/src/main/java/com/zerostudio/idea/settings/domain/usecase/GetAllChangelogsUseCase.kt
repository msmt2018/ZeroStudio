package com.zerostudio.idea.settings.domain.usecase

import android.content.Context
import com.zerostudio.idea.adb.connection.R
import com.zerostudio.idea.settings.data.source.VersionToChangelogs
import com.zerostudio.idea.settings.data.source.versionToChangelogsMap
import com.zerostudio.idea.settings.domain.model.ChangelogItem

class GetAllChangelogsUseCase(
    private val context: Context,
    private val versionToChangelogs: List<VersionToChangelogs> = versionToChangelogsMap
) {
    operator fun invoke(): List<ChangelogItem> {
        return versionToChangelogs.map { item ->

            val text = context.getString(
                if (item.resId != 0) item.resId else R.string.no_changelog_found
            )

            ChangelogItem(versionName = item.version, changelog = text)
        }
    }
}