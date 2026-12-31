# ZeroStudio LSP4J + Jetpack Compose Material 3 完整源码 (Kotlin)

本文档提供与画布中全套 Android Studio / IDEA 风格 LSP 悬浮窗及嵌入式交互一一对应的 **Kotlin 生产级实现**，基于 `org.eclipse.lsp4j` 与 `androidx.compose.material3`。

---

## 1. LSP4J 状态模型与协议状态机 (`LspInteractionStateMachine.kt`)

```kotlin
package com.zerostudio.ide.lsp

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import org.eclipse.lsp4j.*
import org.eclipse.lsp4j.services.LanguageServer

@Immutable
sealed interface PrimaryLspOverlay {
    data object None : PrimaryLspOverlay

    data class Completion(
        val items: List<CompletionItem>,
        val selectedIndex: Int = 0,
        val resolvedDoc: String? = null
    ) : PrimaryLspOverlay

    data class DiagnosticsHover(
        val diagnostic: Diagnostic,
        val fileDiagnostics: List<Diagnostic>,
        val currentIndex: Int
    ) : PrimaryLspOverlay

    data class QuickFix(
        val diagnostic: Diagnostic,
        val actions: List<CodeAction>,
        val selectedIndex: Int = 0
    ) : PrimaryLspOverlay

    data class QuickDoc(
        val symbolName: String,
        val packageName: String,
        val signature: String,
        val kdocMarkdown: String
    ) : PrimaryLspOverlay

    data class InlineRename(
        val range: Range,
        val newName: String,
        val occurrenceCount: Int,
        val searchInComments: Boolean = true
    ) : PrimaryLspOverlay

    data class ShowUsages(
        val symbolName: String,
        val locations: List<Location>,
        val selectedIndex: Int = 0,
        val previewLines: List<String> = emptyList()
    ) : PrimaryLspOverlay

    data class DiagnosticsList(
        val fileUri: String,
        val diagnostics: List<Diagnostic>
    ) : PrimaryLspOverlay

    data class GutterDiffOrCodeLens(
        val showDiff: Boolean,
        val line: Int,
        val oldCode: String,
        val newCode: String,
        val lenses: List<CodeLens>
    ) : PrimaryLspOverlay

    data class DocumentOutline(
        val symbols: List<DocumentSymbol>,
        val query: String = ""
    ) : PrimaryLspOverlay

    data class CallHierarchy(
        val root: CallHierarchyItem,
        val incoming: Boolean = true,
        val incomingCalls: List<CallHierarchyIncomingCall> = emptyList(),
        val outgoingCalls: List<CallHierarchyOutgoingCall> = emptyList()
    ) : PrimaryLspOverlay

    data class ColorPicker(
        val colorInfo: ColorInformation,
        val argbHex: String
    ) : PrimaryLspOverlay
}

@Immutable
data class SignatureHelpState(
    val signatures: List<SignatureInformation>,
    val activeSignature: Int = 0,
    val activeParameter: Int = 0
)

@Immutable
data class SelectionRangeState(
    val chain: List<Range>,
    val depthIndex: Int = 0
)

@Immutable
sealed interface DockBarMode {
    data class Contextual(
        val fixCount: Int,
        val canFoldCurrentBlock: Boolean
    ) : DockBarMode

    data class SnippetTabstops(
        val currentStop: Int,
        val totalStops: Int
    ) : DockBarMode
}

@Immutable
data class LspEditorUiState(
    val fileUri: String = "",
    val cursorLine: Int = 0,
    val cursorCharacter: Int = 0,
    val primaryOverlay: PrimaryLspOverlay = PrimaryLspOverlay.None,
    val signatureHelp: SignatureHelpState? = null,
    val selectionRange: SelectionRangeState? = null,
    val diagnostics: List<Diagnostic> = emptyList(),
    val inlayHints: List<InlayHint> = emptyList(),
    val dockBarMode: DockBarMode = DockBarMode.Contextual(fixCount = 0, canFoldCurrentBlock = true)
)

class LspSessionManager(
    private val server: LanguageServer,
    private val scope: CoroutineScope
) {
    private val _uiState = MutableStateFlow(LspEditorUiState())
    val uiState: StateFlow<LspEditorUiState> = _uiState.asStateFlow()

    fun onPublishDiagnostics(params: PublishDiagnosticsParams) {
        val sorted = params.diagnostics.sortedBy { it.range.start.line }
        _uiState.update { state ->
            state.copy(
                diagnostics = sorted,
                dockBarMode = DockBarMode.Contextual(
                    fixCount = sorted.count { it.severity == DiagnosticSeverity.Error },
                    canFoldCurrentBlock = true
                )
            )
        }
    }

    fun triggerCompletion(uri: String, pos: Position) = scope.launch {
        val result = server.textDocumentService.completion(
            CompletionParams(TextDocumentIdentifier(uri), pos)
        ).await()
        val items = if (result.isLeft) result.left else result.right.items
        _uiState.update {
            it.copy(primaryOverlay = PrimaryLspOverlay.Completion(items = items))
        }
    }

    fun triggerSignatureHelp(uri: String, pos: Position) = scope.launch {
        val help = server.textDocumentService.signatureHelp(
            SignatureHelpParams(TextDocumentIdentifier(uri), pos)
        ).await()
        if (help != null && help.signatures.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    signatureHelp = SignatureHelpState(
                        signatures = help.signatures,
                        activeSignature = help.activeSignature ?: 0,
                        activeParameter = help.activeParameter ?: 0
                    )
                )
            }
        }
    }

    fun cycleSignatureOverload(delta: Int) {
        _uiState.update { state ->
            val sig = state.signatureHelp ?: return@update state
            val next = (sig.activeSignature + delta + sig.signatures.size) % sig.signatures.size
            state.copy(signatureHelp = sig.copy(activeSignature = next))
        }
    }

    fun openDiagnosticsList() {
        _uiState.update { state ->
            state.copy(
                primaryOverlay = PrimaryLspOverlay.DiagnosticsList(
                    fileUri = state.fileUri,
                    diagnostics = state.diagnostics
                )
            )
        }
    }

    fun openDiagnosticHover(index: Int) {
        _uiState.update { state ->
            val list = state.diagnostics
            if (list.isEmpty()) return@update state
            val safeIdx = index.coerceIn(0, list.lastIndex)
            state.copy(
                cursorLine = list[safeIdx].range.start.line,
                primaryOverlay = PrimaryLspOverlay.DiagnosticsHover(
                    diagnostic = list[safeIdx],
                    fileDiagnostics = list,
                    currentIndex = safeIdx
                )
            )
        }
    }

    fun openQuickFixFromDiagnostic(uri: String, diagnostic: Diagnostic) = scope.launch {
        val context = CodeActionContext(listOf(diagnostic))
        val result = server.textDocumentService.codeAction(
            CodeActionParams(TextDocumentIdentifier(uri), diagnostic.range, context)
        ).await()
        val actions = result.mapNotNull { it.right }
        _uiState.update {
            it.copy(
                primaryOverlay = PrimaryLspOverlay.QuickFix(
                    diagnostic = diagnostic,
                    actions = actions
                )
            )
        }
    }

    fun triggerHover(uri: String, pos: Position) = scope.launch {
        val hover = server.textDocumentService.hover(
            HoverParams(TextDocumentIdentifier(uri), pos)
        ).await() ?: return@launch
        val markdown = hover.contents.right?.value ?: ""
        _uiState.update {
            it.copy(
                primaryOverlay = PrimaryLspOverlay.QuickDoc(
                    symbolName = "ModalBottomSheet",
                    packageName = "androidx.compose.material3",
                    signature = markdown.lineSequence().firstOrNull().orEmpty(),
                    kdocMarkdown = markdown
                )
            )
        }
    }

    fun triggerReferences(uri: String, pos: Position) = scope.launch {
        val refs = server.textDocumentService.references(
            ReferenceParams(TextDocumentIdentifier(uri), pos, ReferenceContext(true))
        ).await()
        _uiState.update {
            it.copy(
                primaryOverlay = PrimaryLspOverlay.ShowUsages(
                    symbolName = "ContainerRunner",
                    locations = refs
                )
            )
        }
    }

    fun triggerDocumentOutline(uri: String) = scope.launch {
        val symbols = server.textDocumentService.documentSymbol(
            DocumentSymbolParams(TextDocumentIdentifier(uri))
        ).await().mapNotNull { it.right }
        _uiState.update {
            it.copy(primaryOverlay = PrimaryLspOverlay.DocumentOutline(symbols = symbols))
        }
    }

    fun stepSelectionRange(delta: Int) {
        _uiState.update { state ->
            val sel = state.selectionRange ?: return@update state
            val next = (sel.depthIndex + delta).coerceIn(0, sel.chain.lastIndex)
            state.copy(selectionRange = sel.copy(depthIndex = next))
        }
    }

    fun dismissPrimaryOverlay() {
        _uiState.update { it.copy(primaryOverlay = PrimaryLspOverlay.None) }
    }
}
```

---

## 2. 悬浮窗与嵌入式组件库 (`LspFloatingWindows.kt`)

```kotlin
package com.zerostudio.ide.lsp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.zerostudio.ide.lsp.*
import org.eclipse.lsp4j.DiagnosticSeverity

object LspPalette {
    val SurfaceLowest = Color(0xFF0F0D13)
    val SurfaceContainer = Color(0xFF211F24)
    val SurfaceContainerHigh = Color(0xFF2B292F)
    val Outline = Color(0xFF948E9C)
    val OutlineVariant = Color(0xFF494551)
    val Primary = Color(0xFFCFBCFF)
    val PrimaryContainer = Color(0xFF6750A4)
    val OnPrimaryContainer = Color(0xFFE0D2FF)
    val Ice = Color(0xFF56CFE1)
    val Coral = Color(0xFFE86A42)
    val Error = Color(0xFFFFB4AB)
    val ErrorContainer = Color(0xFF93000A)
    val Warning = Color(0xFFE7C365)
}

/**
 * 1. 参数签名提示气泡 (强制锚定在光标行上方，避免遮挡下方补全弹窗)
 */
@Composable
fun LspSignatureHelpBubble(
    state: SignatureHelpState,
    onPrevOverload: () -> Unit,
    onNextOverload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sig = state.signatures.getOrNull(state.activeSignature) ?: return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevOverload, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous Overload")
                }
                Text(
                    text = "${state.activeSignature + 1}/${state.signatures.size}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                )
                IconButton(onClick = onNextOverload, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next Overload")
                }
            }
            VerticalDivider(modifier = Modifier.height(18.dp), color = LspPalette.OutlineVariant)
            Text(
                text = buildAnnotatedString {
                    val activeParam = sig.parameters.getOrNull(state.activeParameter)?.label?.left
                    if (activeParam != null && sig.label.contains(activeParam)) {
                        val start = sig.label.indexOf(activeParam)
                        append(sig.label.substring(0, start))
                        withStyle(
                            SpanStyle(
                                color = LspPalette.Primary,
                                fontWeight = FontWeight.SemiBold,
                                background = LspPalette.PrimaryContainer.copy(alpha = 0.4f)
                            )
                        ) { append(activeParam) }
                        append(sig.label.substring(start + activeParam.length))
                    } else {
                        append(sig.label)
                    }
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 2. 诊断悬浮窗 (含 More... 无缝切换至 QuickFix 与 ↑↓ 诊断导航)
 */
@Composable
fun LspDiagnosticsHoverWindow(
    overlay: PrimaryLspOverlay.DiagnosticsHover,
    onMoreActions: () -> Unit,
    onPrevDiag: () -> Unit,
    onNextDiag: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isError = overlay.diagnostic.severity == DiagnosticSeverity.Error
    val accent = if (isError) LspPalette.Error else LspPalette.Warning

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isError) Icons.Rounded.Error else Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = accent
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = overlay.diagnostic.message,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${overlay.diagnostic.source ?: "kotlin-lsp"} · [${overlay.diagnostic.code?.left ?: "DIAG"}]",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = LspPalette.OutlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onMoreActions, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("More...", color = LspPalette.Primary)
                    }
                }
                Row {
                    IconButton(onClick = onPrevDiag, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Previous Error")
                    }
                    IconButton(onClick = onNextDiag, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Next Error")
                    }
                }
            }
        }
    }
}

/**
 * 3. 符号引用与多定义预览窗 (Show Usages: 单击下方 5 行预览，再次点击跳转)
 */
@Composable
fun LspShowUsagesWindow(
    overlay: PrimaryLspOverlay.ShowUsages,
    onSelectIndex: (Int) -> Unit,
    onJumpToLocation: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Usages of ${overlay.symbolName}", style = MaterialTheme.typography.titleSmall)
                Text("${overlay.locations.size} hits", style = MaterialTheme.typography.labelSmall)
            }
            LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                itemsIndexed(overlay.locations) { idx, loc ->
                    val selected = idx == overlay.selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) LspPalette.PrimaryContainer else Color.Transparent)
                            .clickable {
                                if (selected) onJumpToLocation(idx) else onSelectIndex(idx)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${loc.range.start.line + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        )
                        Text(
                            text = loc.uri.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            HorizontalDivider(color = LspPalette.Outline)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceLowest)
                    .padding(10.dp)
            ) {
                overlay.previewLines.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * 4. 行内幽灵提示 (InlayHint) 与键盘伴随操作条 (Contextual Action Bar & Snippet Tabstops)
 */
@Composable
fun LspInlayHintPill(
    label: String,
    onMaterialize: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(LspPalette.SurfaceContainerHigh)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onMaterialize()
            }
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun LspKeyboardDockBar(
    mode: DockBarMode,
    onOpenQuickFix: () -> Unit,
    onToggleFold: () -> Unit,
    onStepTabstop: (Int) -> Unit,
    onFinishSnippet: () -> Unit,
    onInsertSymbol: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (mode is DockBarMode.SnippetTabstops) CircleShape else RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline)
    ) {
        when (mode) {
            is DockBarMode.Contextual -> Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (mode.fixCount > 0) {
                        FilledTonalButton(
                            onClick = onOpenQuickFix,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = LspPalette.ErrorContainer,
                                contentColor = LspPalette.Error
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${mode.fixCount} fixes")
                        }
                    }
                    if (mode.canFoldCurrentBlock) {
                        IconButton(onClick = onToggleFold, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.UnfoldLess, contentDescription = "Fold Block")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Tab", "( )", "{ }", "=").forEach { sym ->
                        TextButton(onClick = { onInsertSymbol(sym) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(sym, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }

            is DockBarMode.SnippetTabstops -> Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$${mode.currentStop}/${mode.totalStops}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = LspPalette.Ice
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { onStepTabstop(-1) }) { Text("↑ 上一个") }
                    FilledTonalButton(onClick = { onStepTabstop(1) }) { Text("↓ 下一个") }
                    Button(onClick = onFinishSnippet) { Text("✓ 完成") }
                }
            }
        }
    }
}
```

---

## 3. 补全与快速修复悬浮窗 (`LspCompletionAndQuickFix.kt`)

```kotlin
package com.zerostudio.ide.lsp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerostudio.ide.lsp.PrimaryLspOverlay
import org.eclipse.lsp4j.CompletionItem

/**
 * 5. 代码补全悬浮窗 (支持 Compact 单栏 + 可展开 QuickDoc / Expanded 双栏)
 */
@Composable
fun LspCompletionWindow(
    overlay: PrimaryLspOverlay.Completion,
    isExpanded: Boolean,
    onSelect: (Int) -> Unit,
    onCommit: (CompletionItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Row(modifier = Modifier.heightIn(max = 320.dp)) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(overlay.items) { idx, item ->
                    val selected = idx == overlay.selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) LspPalette.PrimaryContainer else Color.Transparent)
                            .clickable { if (selected) onCommit(item) else onSelect(idx) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = LspPalette.SurfaceContainer
                            ) {
                                Text(
                                    text = item.kind?.name?.firstOrNull()?.toString() ?: "S",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = LspPalette.Ice
                                )
                            }
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = item.detail.orEmpty(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            if (isExpanded && !overlay.resolvedDoc.isNullOrBlank()) {
                VerticalDivider(color = LspPalette.OutlineVariant)
                Column(
                    modifier = Modifier
                        .width(280.dp)
                        .background(LspPalette.SurfaceContainer)
                        .padding(12.dp)
                ) {
                    Text("Quick Documentation", style = MaterialTheme.typography.labelMedium, color = LspPalette.Primary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = overlay.resolvedDoc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * 6. 快速修复弹窗 (textDocument/codeAction + Diff 预览)
 */
@Composable
fun LspQuickFixWindow(
    overlay: PrimaryLspOverlay.QuickFix,
    onSelectAction: (Int) -> Unit,
    onApplyAction: (Int) -> Unit,
    onBackToDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = LspPalette.Error, modifier = Modifier.size(18.dp))
                    Text("Quick Fixes & Intentions", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = onBackToDiagnostics) {
                    Text("← Diagnostics", color = LspPalette.Primary)
                }
            }
            overlay.actions.forEachIndexed { idx, action ->
                val selected = idx == overlay.selectedIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (selected) LspPalette.PrimaryContainer else Color.Transparent)
                        .clickable { if (selected) onApplyAction(idx) else onSelectAction(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(action.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
```

---

## 4. 纯符号文档、内联重命名、诊断列表与 Git/CodeLens (`LspCoreWindows.kt`)

```kotlin
package com.zerostudio.ide.lsp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerostudio.ide.lsp.PrimaryLspOverlay
import org.eclipse.lsp4j.DiagnosticSeverity

/**
 * 7. 纯符号文档悬浮窗 (textDocument/hover · Quick Documentation)
 */
@Composable
fun LspQuickDocWindow(
    overlay: PrimaryLspOverlay.QuickDoc,
    onJumpDeclaration: () -> Unit,
    onFindUsages: () -> Unit,
    onCopySignature: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(overlay.packageName, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = LspPalette.Ice)
                Text(overlay.signature, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
            HorizontalDivider(color = LspPalette.OutlineVariant)
            Column(
                modifier = Modifier
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = overlay.kdocMarkdown,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(color = LspPalette.OutlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onJumpDeclaration) { Text("Declaration") }
                    TextButton(onClick = onFindUsages) { Text("Usages") }
                }
                TextButton(onClick = onCopySignature) { Text("Copy") }
            }
        }
    }
}

/**
 * 8. 内联重命名浮窗 (textDocument/prepareRename + rename)
 */
@Composable
fun LspInlineRenamePopover(
    overlay: PrimaryLspOverlay.InlineRename,
    onNameChange: (String) -> Unit,
    onToggleComments: (Boolean) -> Unit,
    onConfirmRefactor: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Rename Symbol (${overlay.occurrenceCount} occurrences)", style = MaterialTheme.typography.labelMedium, color = LspPalette.Primary)
                Text("prepareRename", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = overlay.newName,
                    onValueChange = onNameChange,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
                Button(onClick = onConfirmRefactor) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refactor")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = overlay.searchInComments, onCheckedChange = onToggleComments)
                Text("Search in comments and strings", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * 9. 诊断信息列表浮层 (全局聚合列表，点击直达对应行并呼出诊断悬浮窗)
 */
@Composable
fun LspDiagnosticsListOverlay(
    overlay: PrimaryLspOverlay.DiagnosticsList,
    onSelectDiagnostic: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("File Diagnostics (${overlay.diagnostics.size})", style = MaterialTheme.typography.titleSmall)
                Text("Sorted by line", style = MaterialTheme.typography.labelSmall)
            }
            LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                itemsIndexed(overlay.diagnostics) { idx, diag ->
                    val isError = diag.severity == DiagnosticSeverity.Error
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectDiagnostic(idx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isError) Icons.Rounded.Error else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (isError) LspPalette.Error else LspPalette.Warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(diag.message, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Line ${diag.range.start.line + 1} · ${diag.code?.left ?: "DIAG"}", style = MaterialTheme.typography.labelSmall)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/**
 * 10. Git Gutter Diff & CodeLens 操作气泡
 */
@Composable
fun LspGutterDiffAndCodeLensCard(
    overlay: PrimaryLspOverlay.GutterDiffOrCodeLens,
    onRollback: () -> Unit,
    onCopyOld: () -> Unit,
    onRunLensCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        if (overlay.showDiff) {
            Column {
                Text(
                    text = "Git Gutter Diff (Line ${overlay.line + 1})",
                    modifier = Modifier.fillMaxWidth().background(LspPalette.SurfaceContainer).padding(10.dp),
                    style = MaterialTheme.typography.labelMedium
                )
                Column(modifier = Modifier.fillMaxWidth().background(LspPalette.SurfaceLowest).padding(10.dp)) {
                    Text("- ${overlay.oldCode}", color = LspPalette.Error, fontFamily = FontFamily.Monospace)
                    Text("+ ${overlay.newCode}", color = LspPalette.Ice, fontFamily = FontFamily.Monospace)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().background(LspPalette.SurfaceContainer).padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Button(
                        onClick = onRollback,
                        colors = ButtonDefaults.buttonColors(containerColor = LspPalette.ErrorContainer, contentColor = LspPalette.Error)
                    ) { Text("Rollback") }
                    OutlinedButton(onClick = onCopyOld) { Text("Copy Old") }
                }
            }
        } else {
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                overlay.lenses.forEach { lens ->
                    val title = lens.command?.title ?: "Run"
                    FilledTonalButton(
                        onClick = { onRunLensCommand(lens.command?.command.orEmpty()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(title)
                    }
                }
            }
        }
    }
}
```

---

## 5. 进阶 LSP 组件与服务监控 (`LspAdvancedWindows.kt`)

```kotlin
package com.zerostudio.ide.lsp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.zerostudio.ide.lsp.PrimaryLspOverlay
import com.zerostudio.ide.lsp.SelectionRangeState

/**
 * 11. 符号大纲与面包屑过滤浮窗 (textDocument/documentSymbol)
 */
@Composable
fun LspDocumentOutlineWindow(
    overlay: PrimaryLspOverlay.DocumentOutline,
    onQueryChange: (String) -> Unit,
    onJumpToLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = overlay.symbols.filter {
        overlay.query.isBlank() || it.name.contains(overlay.query, ignoreCase = true)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            OutlinedTextField(
                value = overlay.query,
                onValueChange = onQueryChange,
                placeholder = { Text("Filter symbols...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(8.dp)
            )
            LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                items(filtered) { sym ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToLine(sym.range.start.line) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(sym.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                        Text("Ln ${sym.range.start.line + 1}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        }
    }
}

/**
 * 12. 调用层级与继承树底部抽屉 (prepareCallHierarchy)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LspCallHierarchySheet(
    overlay: PrimaryLspOverlay.CallHierarchy,
    onSwitchDirection: (Boolean) -> Unit,
    onJumpToCall: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LspPalette.SurfaceContainerHigh) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(overlay.root.name, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = overlay.incoming, onClick = { onSwitchDirection(true) }, label = { Text("Incoming") })
                    FilterChip(selected = !overlay.incoming, onClick = { onSwitchDirection(false) }, label = { Text("Outgoing") })
                }
            }
            if (overlay.incoming) {
                overlay.incomingCalls.forEach { call ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(call.from.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                        IconButton(onClick = { onJumpToCall(call.from.range.start.line) }) {
                            Icon(Icons.Rounded.ArrowOutward, contentDescription = "Jump", tint = LspPalette.Primary)
                        }
                    }
                }
            } else {
                overlay.outgoingCalls.forEach { call ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(call.to.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                        IconButton(onClick = { onJumpToCall(call.to.range.start.line) }) {
                            Icon(Icons.Rounded.ArrowOutward, contentDescription = "Jump", tint = LspPalette.Primary)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 13. 颜色选择器浮窗 (textDocument/documentColor + colorPresentation)
 */
@Composable
fun LspColorPickerPopover(
    overlay: PrimaryLspOverlay.ColorPicker,
    onPickPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = listOf(
        "0xFF7C4DFF" to Color(0xFF7C4DFF),
        "0xFFE86A42" to Color(0xFFE86A42),
        "0xFF56CFE1" to Color(0xFF56CFE1),
        "0xFFE6A938" to Color(0xFFE6A938),
        "0xFF4378A2" to Color(0xFF4378A2),
        "0xFFB83B5E" to Color(0xFFB83B5E)
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(overlay.argbHex, style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (hex, color) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(color)
                            .clickable { onPickPreset(hex) }
                    )
                }
            }
        }
    }
}

/**
 * 14. 选择范围智能扩展胶囊 (textDocument/selectionRange) & 行内 Error Lens
 */
@Composable
fun LspSelectionRangeCapsule(
    state: SelectionRangeState,
    onShrink: () -> Unit,
    onExtend: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 8.dp
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onShrink) { Text("- 缩小") }
            Button(onClick = onExtend) { Text("+ 扩大选区") }
        }
    }
}

@Composable
fun LspInlineErrorLensBanner(
    message: String,
    onExpandDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(LspPalette.ErrorContainer.copy(alpha = 0.35f))
            .clickable(onClick = onExpandDiagnostics)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(Icons.Rounded.Error, contentDescription = null, tint = LspPalette.Error, modifier = Modifier.size(14.dp))
        Text(message, style = MaterialTheme.typography.labelSmall, color = LspPalette.Error)
    }
}
```

---

## 15. 扩展 LSP 3.17 工作区与编辑增强组件源码 (`LspWorkspaceAndEditWindows.kt`)

```kotlin
package com.zerostudio.ide.lsp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.eclipse.lsp4j.*
import org.eclipse.lsp4j.services.LanguageServer

@Immutable
data class WorkspaceSymbolHit(
    val name: String,
    val containerName: String,
    val moduleName: String,
    val kind: SymbolKind,
    val location: Location,
    val previewSignature: String
)

@Immutable
data class ModuleDiagnosticGroup(
    val moduleName: String,
    val fileUri: String,
    val diagnostics: List<Diagnostic>
)

@Immutable
data class FormattingDiffLine(
    val prefix: Char, // '-', '+', ' '
    val text: String
)

/**
 * 15.1 全局符号搜索窗 (workspace/symbol — Search Everywhere)
 */
@Composable
fun LspWorkspaceSymbolWindow(
    query: String,
    onQueryChange: (String) -> Unit,
    hits: List<WorkspaceSymbolHit>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onJumpToSymbol: (WorkspaceSymbolHit) -> Unit,
    isExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    var kindFilter by remember { mutableStateOf("All") }
    val filtered = remember(hits, query, kindFilter) {
        hits.filter { hit ->
            val matchText = query.isBlank() || hit.name.contains(query, ignoreCase = true)
            val matchKind = when (kindFilter) {
                "Class" -> hit.kind == SymbolKind.Class || hit.kind == SymbolKind.Interface
                "Func" -> hit.kind == SymbolKind.Function || hit.kind == SymbolKind.Method
                "@Composable" -> hit.previewSignature.contains("@Composable")
                else -> true
            }
            matchText && matchKind
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 14.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = LspPalette.Primary)
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text("输入类名、函数或 @Composable...") },
                    modifier = Modifier.weight(1f)
                )
                Text("${filtered.size}", style = MaterialTheme.typography.labelMedium, color = LspPalette.IdentifierIce)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("All", "Class", "Func", "@Composable").forEach { chip ->
                    FilterChip(
                        selected = kindFilter == chip,
                        onClick = { kindFilter = chip },
                        label = { Text(chip) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                LazyColumn(modifier = Modifier.weight(if (isExpanded) 0.58f else 1f)) {
                    items(filtered.indices.toList()) { index ->
                        val item = filtered[index]
                        val selected = index == selectedIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) LspPalette.PrimaryContainer.copy(alpha = 0.3f) else LspPalette.SurfaceContainerHigh)
                                .clickable {
                                    onSelectIndex(index)
                                    if (!isExpanded) onJumpToSymbol(item)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.containerName, style = MaterialTheme.typography.labelSmall, color = LspPalette.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(item.moduleName, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = LspPalette.IdentifierIce)
                        }
                    }
                }

                if (isExpanded && filtered.isNotEmpty()) {
                    val active = filtered.getOrElse(selectedIndex) { filtered.first() }
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .background(LspPalette.SurfaceContainerLowest)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(active.location.uri.substringAfterLast('/'), style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = LspPalette.IdentifierIce)
                        Text(active.previewSignature, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = LspPalette.OnSurface)
                    }
                }
            }
        }
    }
}

/**
 * 15.2 全局诊断问题窗 (workspace/diagnostic — Project Problems)
 */
@Composable
fun LspWorkspaceDiagnosticsWindow(
    groups: List<ModuleDiagnosticGroup>,
    onJumpAndFix: (String, Diagnostic) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterSeverity by remember { mutableStateOf<DiagnosticSeverity?>(null) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Project Problems", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                FilterChip(selected = filterSeverity == null, onClick = { filterSeverity = null }, label = { Text("All") })
                FilterChip(selected = filterSeverity == DiagnosticSeverity.Error, onClick = { filterSeverity = DiagnosticSeverity.Error }, label = { Text("Errors") })
                FilterChip(selected = filterSeverity == DiagnosticSeverity.Warning, onClick = { filterSeverity = DiagnosticSeverity.Warning }, label = { Text("Warnings") })
            }

            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                groups.forEach { group ->
                    val itemsForGroup = group.diagnostics.filter { filterSeverity == null || it.severity == filterSeverity }
                    if (itemsForGroup.isNotEmpty()) {
                        item(key = "hdr_${group.moduleName}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(LspPalette.SurfaceContainerLow)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(":${group.moduleName}", style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = LspPalette.Primary)
                                Text("${itemsForGroup.size} issues", style = MaterialTheme.typography.labelSmall, color = LspPalette.OnSurfaceVariant)
                            }
                        }
                        items(itemsForGroup) { diag ->
                            val isError = diag.severity == DiagnosticSeverity.Error
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpAndFix(group.fileUri, diag) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = if (isError) Icons.Rounded.Cancel else Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = if (isError) LspPalette.Error else LspPalette.WarningTertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(diag.message, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                                    Text("${group.fileUri.substringAfterLast('/')}:${diag.range.start.line + 1}", style = MaterialTheme.typography.labelSmall, color = LspPalette.OnSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 15.3 语义高亮与联动编辑控制窗 (documentHighlight + linkedEditingRange)
 */
@Composable
fun LspLinkedEditingAndHighlightOverlay(
    tagText: String,
    onTagTextChange: (String) -> Unit,
    writeCount: Int,
    readCount: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Link, contentDescription = null, tint = LspPalette.Primary, modifier = Modifier.size(16.dp))
                    Text("Linked Editing", style = MaterialTheme.typography.titleSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("W:$writeCount", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = LspPalette.Primary)
                    Text("R:$readCount", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = LspPalette.IdentifierIce)
                }
            }
            OutlinedTextField(
                value = tagText,
                onValueChange = onTagTextChange,
                singleLine = true,
                label = { Text("同步修改成对标签") },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * 15.4 代码格式化与导入整理预览窗 (textDocument/formatting + rangeFormatting)
 */
@Composable
fun LspFormattingDiffPreviewWindow(
    fileName: String,
    diffLines: List<FormattingDiffLine>,
    optimizeImports: Boolean,
    onToggleOptimizeImports: (Boolean) -> Unit,
    onFormatSelection: () -> Unit,
    onApplyFullFormatting: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LspPalette.SurfaceContainerHigh,
        border = BorderStroke(1.dp, LspPalette.Outline),
        shadowElevation = 14.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Reformat: $fileName", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = optimizeImports, onCheckedChange = onToggleOptimizeImports)
                    Text("Optimize imports", style = MaterialTheme.typography.labelSmall)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainerLowest)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                diffLines.forEach { line ->
                    val bg = when (line.prefix) {
                        '-' -> LspPalette.ErrorContainer.copy(alpha = 0.32f)
                        '+' -> LspPalette.PrimaryContainer.copy(alpha = 0.32f)
                        else -> LspPalette.SurfaceContainerLowest
                    }
                    val fg = when (line.prefix) {
                        '-' -> LspPalette.Error
                        '+' -> LspPalette.IdentifierIce
                        else -> LspPalette.OnSurfaceVariant
                    }
                    Text(
                        text = "${line.prefix} ${line.text}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = fg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(bg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LspPalette.SurfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onFormatSelection) { Text("Format Selection") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onApplyFullFormatting) { Text("Apply Formatting") }
            }
        }
    }
}

/**
 * 15.5 LSP4J 扩展协议调用桥接 (WorkspaceSymbol / WorkspaceDiagnostic / LinkedEditing / Formatting)
 */
suspend fun fetchWorkspaceSymbols(server: LanguageServer, query: String): List<WorkspaceSymbol> {
    val result = server.workspaceService.symbol(WorkspaceSymbolParams(query)).get()
    return if (result.isLeft) result.left else result.right.map { ws ->
        WorkspaceSymbol(ws.name, ws.kind, ws.location, ws.containerName)
    }
}

suspend fun fetchLinkedEditingRanges(
    server: LanguageServer,
    uri: String,
    position: Position
): LinkedEditingRanges? {
    return server.textDocumentService.linkedEditingRange(
        LinkedEditingRangeParams(TextDocumentIdentifier(uri), position)
    ).get()
}

suspend fun fetchFormattingEdits(
    server: LanguageServer,
    uri: String,
    tabSize: Int = 4,
    insertSpaces: Boolean = true
): List<TextEdit> {
    val options = FormattingOptions(tabSize, insertSpaces)
    return server.textDocumentService.formatting(
        DocumentFormattingParams(TextDocumentIdentifier(uri), options)
    ).get().orEmpty()
}
```
