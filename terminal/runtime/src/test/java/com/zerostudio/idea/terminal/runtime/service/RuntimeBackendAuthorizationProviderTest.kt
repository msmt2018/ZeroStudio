package com.zerostudio.idea.terminal.runtime.service

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessRequester
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessResult
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessStatus
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RuntimeBackendAuthorizationProviderTest {
    @Test
    fun consentIsRequiredBeforeRootRequesterIsInvoked() {
        var requestCount = 0
        val provider = RuntimeBackendAuthorizationProvider(
            rootAccessRequester = RootAccessRequester { _, _ ->
                requestCount += 1
                grantedRootResult()
            },
        )

        val result = provider.authorizeChroot(
            userConfirmed = false,
            rootfsId = ROOTFS_ID,
            sessionId = SESSION_ID,
            clientId = CLIENT_ID,
        )

        assertFalse(result.authorized)
        assertNotNull(result.backendId)
        assertTrue(result.authorizationToken == null)
        assertTrue(requestCount == 0)
        provider.close()
    }

    @Test
    fun issuedTokenIsBoundToSessionRootfsClientAndCanOnlyBeConsumedOnce() {
        val provider = RuntimeBackendAuthorizationProvider(
            rootAccessRequester = RootAccessRequester { confirmed, _ ->
                assertTrue(confirmed)
                grantedRootResult()
            },
        )
        val authorization = provider.authorizeChroot(
            userConfirmed = true,
            rootfsId = ROOTFS_ID,
            sessionId = SESSION_ID,
            clientId = CLIENT_ID,
        )
        val token = authorization.authorizationToken
        assertTrue(authorization.authorized)
        assertNotNull(token)

        val request = runtimeRequest()
        assertTrue(provider.isAuthorized(token!!, request, installedRootfs()))
        assertFalse(provider.isAuthorized(token, request, installedRootfs()))
        provider.close()
    }

    @Test
    fun tokenIsRejectedForDifferentRootfsAndInvalidated() {
        val provider = grantedProvider()
        val authorization = provider.authorizeChroot(true, ROOTFS_ID, SESSION_ID, CLIENT_ID)
        val request = runtimeRequest().copy(rootfsId = RootfsId("other-rootfs"))

        assertFalse(provider.isAuthorized(authorization.authorizationToken!!, request, installedRootfs()))
        assertFalse(provider.isAuthorized(
            authorization.authorizationToken,
            runtimeRequest(),
            installedRootfs(),
        ))
        provider.close()
    }

    @Test
    fun tokenIsBoundToClientAndSessionIdentity() {
        val provider = grantedProvider()
        val authorization = provider.authorizeChroot(true, ROOTFS_ID, SESSION_ID, CLIENT_ID)
        val wrongClient = runtimeRequest().copy(
            clientId = RuntimeClientId("another-client"),
        )

        assertFalse(provider.isAuthorized(authorization.authorizationToken!!, wrongClient, installedRootfs()))
        assertFalse(provider.isAuthorized(
            authorization.authorizationToken,
            runtimeRequest(),
            installedRootfs(),
        ))

        val second = provider.authorizeChroot(true, ROOTFS_ID, SESSION_ID, CLIENT_ID)
        val wrongSession = runtimeRequest().copy(
            sessionId = RuntimeSessionId("another-session"),
        )
        assertFalse(provider.isAuthorized(second.authorizationToken!!, wrongSession, installedRootfs()))
        provider.close()
    }

    @Test
    fun commandGrantIsBoundToCommandRootfsClientAndCanOnlyBeConsumedOnce() {
        val provider = grantedProvider()
        val commandId = RuntimeCommandId("command-authorization-1")
        val authorization = provider.authorizeChrootCommand(
            userConfirmed = true,
            rootfsId = ROOTFS_ID,
            commandId = commandId,
            clientId = CLIENT_ID,
        )
        val token = authorization.authorizationToken!!
        val request = RuntimeCommandRequest(
            rootfsId = ROOTFS_ID,
            executable = "/bin/bash",
            commandId = commandId,
            clientId = CLIENT_ID,
            backendAuthorizationToken = token,
            backendId = "chroot",
        )

        assertTrue(authorization.authorized)
        assertTrue(provider.isCommandAuthorized(token, commandId, request, installedRootfs()))
        assertFalse(provider.isCommandAuthorized(token, commandId, request, installedRootfs()))
        provider.close()
    }

    @Test
    fun commandGrantIsRejectedForDifferentClientAndInvalidated() {
        val provider = grantedProvider()
        val commandId = RuntimeCommandId("command-authorization-2")
        val authorization = provider.authorizeChrootCommand(true, ROOTFS_ID, commandId, CLIENT_ID)
        val request = RuntimeCommandRequest(
            rootfsId = ROOTFS_ID,
            executable = "/bin/bash",
            commandId = commandId,
            clientId = RuntimeClientId("different-client"),
            backendAuthorizationToken = authorization.authorizationToken,
            backendId = "chroot",
        )

        assertFalse(
            provider.isCommandAuthorized(
                authorization.authorizationToken!!,
                commandId,
                request,
                installedRootfs(),
            ),
        )
        provider.close()
    }

    @Test
    fun deniedRootManagerDoesNotIssueToken() {
        val provider = RuntimeBackendAuthorizationProvider(
            rootAccessRequester = RootAccessRequester { _, _ ->
                RootAccessResult(
                    status = RootAccessStatus.DENIED,
                    suExecutable = File("/system/bin/su"),
                    effectiveUid = 2000,
                    diagnostic = "denied",
                )
            },
        )

        val result = provider.authorizeChroot(true, ROOTFS_ID, SESSION_ID, CLIENT_ID)

        assertFalse(result.authorized)
        assertTrue(result.authorizationToken == null)
        provider.close()
    }

    @Test
    fun expiredTokenIsRejected() {
        var now = 10_000L
        val provider = RuntimeBackendAuthorizationProvider(
            rootAccessRequester = RootAccessRequester { _, _ -> grantedRootResult() },
            clock = { now },
            tokenLifetimeMillis = 5_000L,
        )
        val authorization = provider.authorizeChroot(true, ROOTFS_ID, SESSION_ID, CLIENT_ID)
        now += 5_001L

        assertFalse(provider.isAuthorized(
            authorization.authorizationToken!!,
            runtimeRequest(),
            installedRootfs(),
        ))
        provider.close()
    }

    private fun grantedProvider() = RuntimeBackendAuthorizationProvider(
        rootAccessRequester = RootAccessRequester { _, _ -> grantedRootResult() },
    )

    private fun runtimeRequest() = RuntimeSessionRequest(
        rootfsId = ROOTFS_ID,
        purpose = RuntimeSessionPurpose.INTERACTIVE,
        lifecycle = RuntimeLifecyclePolicy.ServiceOwned,
        backendId = "chroot",
        backendAuthorizationToken = "test-token",
        clientId = CLIENT_ID,
        sessionId = SESSION_ID,
    )

    private fun installedRootfs() = InstalledRootfs(
        rootfsId = ROOTFS_ID.value,
        distribution = "ubuntu",
        release = "noble",
        architecture = "arm64",
        absolutePath = "/data/user/0/com.zerostudio.idea/files/LinuxSystem/ubuntu",
        backendId = "chroot",
        status = RootfsInstallStatus.INSTALLED,
        verified = true,
        installedAtEpochMillis = 1L,
    )

    private fun grantedRootResult() = RootAccessResult(
        status = RootAccessStatus.GRANTED,
        suExecutable = File("/system/bin/su"),
        effectiveUid = 0,
        diagnostic = "granted",
    )

    private companion object {
        val ROOTFS_ID = RootfsId("ubuntu-noble-arm64")
        val SESSION_ID = RuntimeSessionId("session-001")
        val CLIENT_ID = RuntimeClientId("test-client")
    }
}
