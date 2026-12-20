package com.zerostudio.idea.editor.document.io.internal

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

data class IoDispatcher(
  val read: CoroutineDispatcher = Dispatchers.IO,
  val write: CoroutineDispatcher = Dispatchers.IO,
  val codec: CoroutineDispatcher = Dispatchers.Default,
)