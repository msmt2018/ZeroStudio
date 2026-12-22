package com.zerostudio.idea.editor.language.platform.util

/** Synchronous value-producing operation used by read-action APIs. */
fun interface Computable<T> { fun compute(): T }
