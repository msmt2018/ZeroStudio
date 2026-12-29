package com.zerostudio.idea.terminal.libcommons

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class ApplicationContextAbiTest {

    @Test
    fun applicationIsExposedAsPublicStaticVolatileJvmField() {
        val facade = Class.forName(
            "com.zerostudio.idea.terminal.libcommons.ApplicationContextKt"
        )
        val field = facade.getField("application")

        assertEquals(Application::class.java, field.type)
        assertTrue(Modifier.isPublic(field.modifiers))
        assertTrue(Modifier.isStatic(field.modifiers))
        assertTrue(Modifier.isVolatile(field.modifiers))
    }

    @Test
    fun applicationFieldIsDeclaredOnlyByTheSharedFileFacade() {
        val facade = Class.forName(
            "com.zerostudio.idea.terminal.libcommons.ApplicationContextKt"
        )

        val applicationFields = facade.declaredFields.filter { it.name == "application" }

        assertEquals(1, applicationFields.size)
        assertEquals(Application::class.java, applicationFields.single().type)
    }
}
