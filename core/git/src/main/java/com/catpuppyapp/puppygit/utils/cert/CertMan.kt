package com.catpuppyapp.puppygit.utils.cert

import android.content.Context
import android.util.Log
import com.catpuppyapp.puppygit.etc.CertSaver
import com.catpuppyapp.puppygit.play.pro.R
import com.github.git24j.core.Libgit2
import java.io.File

/**
 * Owns the bundled CA trust store and optional user-provided CA certificates.
 *
 * This class deliberately has no dependency on PuppyGit screens, Toasts, or UI state.
 */
object CertMan {
    private const val TAG = "CertMan"

    // Increment only when cert_bundle_pem content changes.
    const val currentVersion = 15

    private const val CERT_BUNDLE_FILE_NAME = "cacertpem"
    private const val CERT_BUNDLE_VERSION_FILE_NAME = "cacertpem-version"

    const val defaultCertBundleDirName = "cert-bundle"
    const val defaultCertUserDirName = "cert-user"
    const val certBundleFileName = CERT_BUNDLE_FILE_NAME
    const val certBundleVersionFileName = CERT_BUNDLE_VERSION_FILE_NAME

    private val sysCertList = listOf(
        CertSaver(file = null, path = "/system/etc/security/cacerts"),
        CertSaver(file = null, path = "/apex/com.android.conscrypt/cacerts"),
    )

    @Volatile
    private var certBundleFile: File? = null

    @Volatile
    private var certBundleVersionFile: File? = null

    fun init(appContext: Context, certBundleDir: File, certUserDir: File) {
        loadAppCert(appContext, certBundleDir)
        loadUserCerts(certUserDir)
    }

    fun loadAppCert(appContext: Context, certBundleDir: File) {
        try {
            createCertBundlePemFileIfNeed(appContext, certBundleDir)
            val bundle = certBundleFile ?: File(certBundleDir, CERT_BUNDLE_FILE_NAME)
            loadCert(CertSaver(file = bundle.canonicalPath))
        } catch (error: Exception) {
            Log.e(TAG, "Unable to load bundled CA certificates", error)
        }
    }

    @Synchronized
    fun createCertBundlePemFileIfNeed(appContext: Context, certBundleDir: File) {
        if (!certBundleDir.exists() && !certBundleDir.mkdirs()) {
            error("Unable to create certificate directory: $certBundleDir")
        }

        val versionFile = File(certBundleDir, CERT_BUNDLE_VERSION_FILE_NAME)
        val bundleFile = File(certBundleDir, CERT_BUNDLE_FILE_NAME)
        certBundleVersionFile = versionFile
        certBundleFile = bundleFile

        val storedVersion = versionFile.takeIf(File::isFile)
            ?.readText()
            ?.trim()
            ?.toIntOrNull()

        if (storedVersion == currentVersion && bundleFile.isFile && bundleFile.length() > 0L) {
            return
        }

        // Invalidate the version before writing so an interrupted update is retried.
        versionFile.delete()
        appContext.resources.openRawResource(R.raw.cert_bundle_pem).use { input ->
            bundleFile.outputStream().buffered().use { output -> input.copyTo(output) }
        }

        check(bundleFile.isFile && bundleFile.length() > 0L) {
            "Bundled CA certificate file was not written"
        }
        versionFile.writeText(currentVersion.toString())
    }

    fun loadCert(certSaver: CertSaver) = loadCerts(listOf(certSaver))

    fun loadCerts(certSaverList: List<CertSaver>) {
        certSaverList.forEach { cert ->
            try {
                Libgit2.optsGitOptSetSslCertLocations(cert.file, cert.path)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to load CA certificate location: $cert", error)
            }
        }
    }

    @Deprecated("Prefer the bundled CA certificate store.")
    fun loadSysCerts() = loadCerts(sysCertList)

    fun loadUserCerts(certUserDir: File) {
        try {
            if (!certUserDir.exists() && !certUserDir.mkdirs()) {
                return
            }
            val certs = certUserDir.listFiles()
                .orEmpty()
                .filter(File::isFile)
                .map { CertSaver(file = it.canonicalPath) }
            loadCerts(certs)
        } catch (error: Exception) {
            Log.w(TAG, "Unable to load user CA certificates", error)
        }
    }
}
