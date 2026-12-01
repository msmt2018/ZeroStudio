package com.catpuppyapp.puppygit.utils

import android.content.Context
import android.util.Log
import com.catpuppyapp.puppygit.jni.SshCert
import com.catpuppyapp.puppygit.play.pro.R
import com.github.git24j.core.Libgit2
import java.io.File

/**
 * Manages libgit2's home directory and SSH known-hosts files.
 *
 * No UI, Activity, Compose state, or application singleton is required.
 */
object Lg2HomeUtils {
    private const val TAG = "Lg2HomeUtils"
    private const val SSH_KNOWN_HOSTS_VERSION = 2
    private const val HOME_DIR_NAME = "lg2home"
    private const val SSH_DIR_NAME = ".ssh"
    private const val KNOWN_HOSTS_FILE_NAME = "known_hosts"
    private const val KNOWN_HOSTS_VERSION_FILE_NAME = "version_known_hosts"
    private const val USER_KNOWN_HOSTS_FILE_NAME = "user_known_hosts"

    private val lock = Any()
    private val userKnownHostItems = linkedSetOf<SshCert>()

    @Volatile private var lg2Home: File? = null
    @Volatile private var sshDir: File? = null
    @Volatile private var knownHostsFile: File? = null
    @Volatile private var knownHostsVersionFile: File? = null
    @Volatile private var userKnownHostsFile: File? = null

    @Synchronized
    fun init(homeBaseDirPath: File, appContext: Context) {
        val home = File(homeBaseDirPath, HOME_DIR_NAME)
        val ssh = File(home, SSH_DIR_NAME)
        check(ssh.exists() || ssh.mkdirs()) { "Unable to create SSH directory: $ssh" }

        lg2Home = home
        sshDir = ssh
        knownHostsFile = File(ssh, KNOWN_HOSTS_FILE_NAME)
        knownHostsVersionFile = File(ssh, KNOWN_HOSTS_VERSION_FILE_NAME)
        userKnownHostsFile = File(ssh, USER_KNOWN_HOSTS_FILE_NAME)

        createBundledKnownHostsIfNeeded(appContext)
        Libgit2.optsGitOptSetHomedir(home.canonicalPath)
        createUserKnownHostsIfNeeded()
        readUserKnownHosts()
    }

    fun getLg2Home(): File {
        val home = checkNotNull(lg2Home) { "Lg2HomeUtils.init() must be called first" }
        if (!home.exists()) check(home.mkdirs()) { "Unable to create libgit2 home: $home" }
        return home
    }

    private fun createBundledKnownHostsIfNeeded(context: Context) {
        val file = checkNotNull(knownHostsFile)
        val versionFile = checkNotNull(knownHostsVersionFile)
        val storedVersion = versionFile.takeIf(File::isFile)
            ?.readText()
            ?.trim()
            ?.toIntOrNull()

        if (storedVersion == SSH_KNOWN_HOSTS_VERSION && file.isFile) return

        file.parentFile?.let { parent ->
            check(parent.exists() || parent.mkdirs()) { "Unable to create SSH directory: $parent" }
        }
        versionFile.delete()
        context.resources.openRawResource(R.raw.known_hosts).use { input ->
            file.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        check(file.isFile) { "Bundled known_hosts file was not created" }
        versionFile.writeText(SSH_KNOWN_HOSTS_VERSION.toString())
    }

    private fun createUserKnownHostsIfNeeded() {
        val file = checkNotNull(userKnownHostsFile)
        file.parentFile?.let { parent ->
            check(parent.exists() || parent.mkdirs()) { "Unable to create SSH directory: $parent" }
        }
        if (!file.exists()) file.createNewFile()
    }

    private fun readUserKnownHosts() {
        val file = checkNotNull(userKnownHostsFile)
        synchronized(lock) {
            userKnownHostItems.clear()
            if (!file.isFile) return
            file.useLines { lines ->
                lines.filter(String::isNotBlank)
                    .mapNotNull(SshCert::parseDbString)
                    .forEach(userKnownHostItems::add)
            }
        }
    }

    fun resetUserKnownHostFile() {
        val file = checkNotNull(userKnownHostsFile) { "Lg2HomeUtils.init() must be called first" }
        synchronized(lock) {
            file.writeText("")
            userKnownHostItems.clear()
        }
    }

    fun getUserKnownHostsFileItems(): Set<SshCert> =
        synchronized(lock) { userKnownHostItems.toSet() }

    fun itemInUserKnownHostsFile(item: SshCert): Boolean =
        synchronized(lock) { item in userKnownHostItems }

    fun addItemToUserKnownHostsFile(item: SshCert) {
        val file = checkNotNull(userKnownHostsFile) { "Lg2HomeUtils.init() must be called first" }
        synchronized(lock) {
            if (!userKnownHostItems.add(item)) return
            val temporary = File(file.parentFile, "${file.name}.tmp")
            try {
                temporary.bufferedWriter().use { writer ->
                    userKnownHostItems.forEach { writer.append(it.toDbString()).append('\n') }
                }
                if (!temporary.renameTo(file)) {
                    file.writeText(temporary.readText())
                    temporary.delete()
                }
            } catch (error: Exception) {
                userKnownHostItems.remove(item)
                temporary.delete()
                Log.e(TAG, "Unable to persist SSH known-host entry", error)
                throw error
            }
        }
    }
}
