package com.zerostudio.idea.editor.language.platform.util.concurrency.annotations

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.CONSTRUCTOR)
@Retention(AnnotationRetention.BINARY)
annotation class RequiresBackgroundThread(val generateAssertion: Boolean = true)
