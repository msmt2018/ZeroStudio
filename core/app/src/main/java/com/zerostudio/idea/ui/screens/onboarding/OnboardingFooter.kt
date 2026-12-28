package com.zerostudio.idea.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun OnboardingFooter(
    index: Int,
    canContinue: Boolean,
    busy: Boolean,
    onContinue: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            when (index) {
                0 -> "轻触胶囊体验触觉反馈与环境说明"
                1 -> if (canContinue) "4 项权限已就绪" else "仍有权限待授权"
                2 -> if (canContinue) "终端环境已就绪" else "需要先安装 Linux RootFS"
                else -> "工具链配置完成后即可开始"
            },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onContinue, enabled = canContinue && !busy) {
            if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
            Text(if (index == 3) "进入应用" else "下一步")
        }
    }
}
