package io.github.rosemoe.sora.lang.analysis

import android.os.Bundle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference

/**
 * Bridges the receiver-per-operation API used by PuppyGit to the shared
 * Sora AnalyzeManager API, which stores its receiver on the manager.
 */
fun AnalyzeManager.reset(
    content: ContentReference,
    extraArguments: Bundle,
    receiver: StyleReceiver?
) {
    setReceiver(receiver)
    reset(content, extraArguments)
}

fun AnalyzeManager.insert(
    start: CharPosition,
    end: CharPosition,
    insertedContent: CharSequence,
    receiver: StyleReceiver?
) {
    setReceiver(receiver)
    insert(start, end, insertedContent)
}

fun AnalyzeManager.delete(
    start: CharPosition,
    end: CharPosition,
    deletedContent: CharSequence,
    receiver: StyleReceiver?
) {
    setReceiver(receiver)
    delete(start, end, deletedContent)
}
