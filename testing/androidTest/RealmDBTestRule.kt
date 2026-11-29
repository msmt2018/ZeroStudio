package com.zerostudio.idea.testing.android.rules

import com.zerostudio.idea.db.IRealmProvider
import com.zerostudio.idea.testing.android.util.NoOpStatement
import io.realm.Realm
import io.realm.log.LogLevel
import io.realm.log.RealmLog
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Rule for Realm DB tests.
 *
 * @author android_zero
 */
class RealmDBTestRule(
    val baseModule: Any? = null,
    vararg val additionalModules: Array<Any>,
) : AbstractAndroidTestRule() {

  inline fun withDb(dbName: String, deleteDbAfterTest: Boolean = true, action: Realm.() -> Unit) {
    val name = dbName.replace(IRealmProvider.PATH_SEPARATOR, '-')
    val realm =
        IRealmProvider.instance().get("/indexing/java/$name") {
          baseModule?.let { baseModule -> modules(baseModule, *additionalModules) }
        }

    try {
      realm.action()
    } finally {
      if (deleteDbAfterTest) {
        realm.configuration.realmDirectory.deleteRecursively()
      }
    }
  }

  override fun apply(base: Statement?, description: Description?): Statement {
    Realm.init(context.applicationContext)
    RealmLog.setLevel(LogLevel.ALL)
    base?.evaluate()
    return NoOpStatement()
  }
}
