package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.performScrollToNode
import org.robolectric.shadows.ShadowDialog
import com.example.core.hostserver.HostServerState
import com.example.core.hostserver.HostServerStatusSnapshot
import com.example.core.pairing.HostPairingQrCodec
import com.example.core.pairing.HostPairingQrPayload
import com.example.core.pairing.HostQrParseResult
import com.example.core.pairing.HostQrValidationErrorCode
import com.example.core.pairing.PairingInvitationSnapshot
import com.example.core.pairing.PairingInvitationStatus
import com.example.core.qr.ParticipantQrCardExporter
import com.example.core.qr.PosMawarQrCodec
import com.example.ui.screens.HostPairingQrContent
import com.example.ui.theme.DarkPosMawarSemanticColors
import com.example.ui.theme.DarkSkyOnSurface
import com.example.ui.theme.DarkSkyOnSurfaceMuted
import com.example.ui.theme.DarkSkySurface
import com.example.ui.theme.LightPosMawarSemanticColors
import com.example.ui.theme.PosMawarContrast
import com.example.ui.theme.PosMawarDarkText
import com.example.ui.theme.PosMawarLightBlue
import com.example.ui.theme.PosMawarMutedText
import com.example.ui.theme.PosMawarPrimaryBlue
import com.example.ui.theme.PosMawarPureBlack
import com.example.ui.theme.PosMawarTheme
import com.example.ui.theme.PosMawarWhite
import com.example.ui.viewmodel.PairingUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosMawarContrastAndPairingQrTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleFingerprint = "ab".repeat(32)
    private val sampleInviteToken = "tok_9f8e7d6c5b4a3210fedcba9876543210abcdef12"

    private fun buildValidPayload(expiresAtEpochMs: Long = System.currentTimeMillis() + 180_000L): HostPairingQrPayload {
        return HostPairingQrPayload(
            version = HostPairingQrCodec.CURRENT_VERSION,
            hostUuid = "host-mawar-01",
            hostName = "Posyandu Mawar",
            ipAddress = "192.168.43.1",
            port = 8443,
            invitationId = "inv-test-001",
            inviteToken = sampleInviteToken,
            expiresAtEpochMs = expiresAtEpochMs,
            certFingerprintSha256 = sampleFingerprint,
        )
    }

    private fun buildInvitation(
        status: PairingInvitationStatus = PairingInvitationStatus.ACTIVE,
        expiresAtEpochMs: Long = System.currentTimeMillis() + 180_000L,
    ): PairingInvitationSnapshot {
        val payload = buildValidPayload(expiresAtEpochMs = expiresAtEpochMs)
        return PairingInvitationSnapshot(
            invitationId = payload.invitationId,
            qrPayloadString = HostPairingQrCodec.encode(payload),
            hostUuid = payload.hostUuid,
            hostIp = payload.ipAddress,
            port = payload.port,
            certFingerprintSha256 = payload.certFingerprintSha256,
            createdAtEpochMs = expiresAtEpochMs - 180_000L,
            expiresAtEpochMs = expiresAtEpochMs,
            status = status,
        )
    }

    private fun runningHostStatus(): HostServerStatusSnapshot = HostServerStatusSnapshot(
        state = HostServerState.RUNNING,
        hostId = "host-mawar-01",
        bindHost = "192.168.43.1",
        displayIpAddress = "192.168.43.1",
        port = 8443,
        certFingerprintSha256 = sampleFingerprint,
    )

    // -------------------------------------------------------------------------
    // 1. WCAG 2.1 Contrast Verification (Light & Dark themes + QR)
    // -------------------------------------------------------------------------

    @Test
    fun `light semantic color pairs meet WCAG AA contrast requirements`() {
        val s = LightPosMawarSemanticColors
        assertTrue(PosMawarContrast.ratio(PosMawarDarkText, PosMawarWhite) >= 4.5)
        assertTrue(PosMawarContrast.ratio(PosMawarDarkText, PosMawarLightBlue) >= 4.5)
        assertTrue(PosMawarContrast.ratio(PosMawarWhite, PosMawarDarkText) >= 4.5)
        assertTrue(PosMawarContrast.ratio(PosMawarMutedText, PosMawarWhite) >= 4.5)
        assertTrue(PosMawarContrast.ratio(PosMawarMutedText, PosMawarLightBlue) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.primaryText, PosMawarWhite) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.primaryText, s.primaryContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onSuccessContainer, s.successContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onSuccessSolid, s.successSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onWarningContainer, s.warningContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onWarningSolid, s.warningSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onErrorContainer, s.errorContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onErrorSolid, s.errorSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onNeutralContainer, s.neutralContainer) >= 4.5)
        // Brand blue button passes large-text/component contrast requirement
        assertTrue(PosMawarContrast.ratio(PosMawarWhite, PosMawarPrimaryBlue) >= 3.0)
        // QR Code maximum contrast 21:1
        assertTrue(PosMawarContrast.ratio(s.qrForeground, s.qrBackground) >= 20.9)
        assertEquals(PosMawarPureBlack, s.qrForeground)
        assertEquals(PosMawarWhite, s.qrBackground)
    }

    @Test
    fun `dark semantic color pairs meet WCAG AA contrast requirements`() {
        val s = DarkPosMawarSemanticColors
        assertTrue(PosMawarContrast.ratio(DarkSkyOnSurface, DarkSkySurface) >= 4.5)
        assertTrue(PosMawarContrast.ratio(DarkSkyOnSurfaceMuted, DarkSkySurface) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.primaryText, DarkSkySurface) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.primaryText, s.primaryContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onSuccessContainer, s.successContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onSuccessSolid, s.successSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onWarningContainer, s.warningContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onWarningSolid, s.warningSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onErrorContainer, s.errorContainer) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onErrorSolid, s.errorSolid) >= 4.5)
        assertTrue(PosMawarContrast.ratio(s.onNeutralContainer, s.neutralContainer) >= 4.5)
        // QR Code must stay pure black on white even in dark theme
        assertTrue(PosMawarContrast.ratio(s.qrForeground, s.qrBackground) >= 20.9)
    }

    // -------------------------------------------------------------------------
    // 2. Host Pairing QR Payload Regression & ZXing Crisp Matrix Round-Trip
    // -------------------------------------------------------------------------

    @Test
    fun `pairing QR preserves POSMAWAR PAIR v1 prefix, decodes cleanly, and rejects participant QR`() {
        val now = 1_770_000_000_000L
        val payload = buildValidPayload(expiresAtEpochMs = now + 180_000L)
        val encoded = HostPairingQrCodec.encode(payload)
        assertTrue(encoded.startsWith("POSMAWAR:PAIR:v1:"))

        // Encode crisp matrix (size=0 as used by PosMawarQrCodeView) and decode back
        val matrix = PosMawarQrCodec.encodeQrMatrix(encoded, size = 280)
        val decodedText = PosMawarQrCodec.decodeFromBitMatrix(matrix)
        assertEquals(encoded, decodedText)

        val parsed = HostPairingQrCodec.parseAndValidate(decodedText!!, nowEpochMs = now)
        assertTrue(parsed is HostQrParseResult.Valid)
        val valid = (parsed as HostQrParseResult.Valid).payload
        assertEquals(payload.hostUuid, valid.hostUuid)
        assertEquals(payload.ipAddress, valid.ipAddress)
        assertEquals(payload.port, valid.port)
        assertEquals(payload.certFingerprintSha256.uppercase(), valid.certFingerprintSha256.uppercase())

        // Participant QR must remain strictly separated and rejected by pairing codec
        val participantQr = "POSMAWAR:PID:a1b2c3d4e5f60718"
        assertTrue(ParticipantQrCardExporter.isValidParticipantQrPayload(participantQr))
        assertFalse(ParticipantQrCardExporter.isValidParticipantQrPayload(encoded))
        val rejected = HostPairingQrCodec.parseAndValidate(participantQr, nowEpochMs = now)
        assertTrue(rejected is HostQrParseResult.Invalid)
        assertEquals(
            HostQrValidationErrorCode.PARTICIPANT_QR_NOT_HOST,
            (rejected as HostQrParseResult.Invalid).code,
        )
    }

    // -------------------------------------------------------------------------
    // 3. HostPairingQrContent UI Tests: Enlarge, Back, Expired, Host Inactive
    // -------------------------------------------------------------------------

    @Test
    fun `HostPairingQrContent renders minimal layout and enlarges QR without regenerating payload`() {
        var generateCalls = 0
        var backCalls = 0
        val inv = buildInvitation()
        val state = PairingUiState(
            serverStatus = runningHostStatus(),
            activeInvitation = inv,
            invitationRemainingSeconds = 120L,
        )

        composeRule.setContent {
            PosMawarTheme {
                HostPairingQrContent(
                    uiState = state,
                    onGenerateInvitation = { generateCalls++ },
                    onCancelInvitation = {},
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = { backCalls++ },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Hubungkan Perangkat Kader").assertIsDisplayed()
        composeRule.onNodeWithText("Pindai QR ini menggunakan perangkat Kader.").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("Host Aktif").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_qr_view").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_countdown_text").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_tap_to_enlarge_hint").assertIsDisplayed()
        composeRule.onNodeWithText("Ketuk QR Code untuk memperbesar").assertIsDisplayed()

        // Pastikan informasi teknis yang tidak diperlukan kader tidak ditampilkan di layar QR
        assertTrue(composeRule.onAllNodesWithText("https://192.168.43.1:8443").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("SHA-256 Pin Sertifikat").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Host UUID").fetchSemanticsNodes().isEmpty())

        // Ketuk QR -> membuka fullscreen tanpa membuat payload baru atau mengubah masa berlaku
        composeRule.onNodeWithTag("host_pairing_qr_view").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_fullscreen_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_fullscreen_qr_view").assertIsDisplayed()
        composeRule.onNodeWithText("Berlaku 02:00").assertIsDisplayed()
        assertEquals(0, generateCalls)

        // Tutup via tombol Tutup
        composeRule.onNodeWithTag("host_pairing_fullscreen_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_fullscreen_dialog").assertDoesNotExist()

        // Buka lagi lewat teks petunjuk dan tutup dengan tombol Back Android
        composeRule.onNodeWithTag("host_pairing_tap_to_enlarge_hint").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_fullscreen_dialog").assertIsDisplayed()
        composeRule.runOnUiThread {
            val latestDialog = ShadowDialog.getLatestDialog() as? ComponentDialog
            assertTrue("Expected active ComponentDialog for fullscreen QR", latestDialog != null)
            latestDialog!!.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodes(hasTestTag("host_pairing_fullscreen_dialog")).fetchSemanticsNodes().isEmpty())

        // Tombol Kembali pada layar utama memanggil onBack
        composeRule.onNodeWithTag("host_pairing_back_button").performClick()
        assertEquals(1, backCalls)
    }

    @Test
    fun `HostPairingQrContent hides expired QR and offers new invitation action`() {
        var generateCalls = 0
        val expiredInv = buildInvitation(
            status = PairingInvitationStatus.EXPIRED,
            expiresAtEpochMs = System.currentTimeMillis() - 10_000L,
        )
        val state = PairingUiState(
            serverStatus = runningHostStatus(),
            activeInvitation = expiredInv,
            invitationRemainingSeconds = 0L,
        )

        composeRule.setContent {
            PosMawarTheme {
                HostPairingQrContent(
                    uiState = state,
                    onGenerateInvitation = { generateCalls++ },
                    onCancelInvitation = {},
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodes(hasTestTag("host_pairing_qr_view")).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("host_pairing_expired_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("host_pairing_generate_button").performClick()
        assertEquals(1, generateCalls)
    }

    @Test
    fun `HostPairingQrContent hides active QR when Host server is inactive`() {
        val state = PairingUiState(
            serverStatus = HostServerStatusSnapshot(state = HostServerState.STOPPED),
            activeInvitation = buildInvitation(),
            invitationRemainingSeconds = 120L,
        )

        composeRule.setContent {
            PosMawarTheme {
                HostPairingQrContent(
                    uiState = state,
                    onGenerateInvitation = {},
                    onCancelInvitation = {},
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Host Tidak Aktif").fetchSemanticsNodes().size >= 2)
        composeRule.onNodeWithTag("host_pairing_inactive_notice").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("host_pairing_qr_view")).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("host_pairing_list")
            .performScrollToNode(hasTestTag("host_pairing_open_server_button"))
        composeRule.onNodeWithTag("host_pairing_open_server_button").assertIsDisplayed()
    }

    @Test
    fun `fullscreen QR dialog drops QR immediately when invitation expires or Host stops`() {
        val stateHolder = mutableStateOf(
            PairingUiState(
                serverStatus = runningHostStatus(),
                activeInvitation = buildInvitation(),
                invitationRemainingSeconds = 10L,
            ),
        )

        composeRule.setContent {
            PosMawarTheme(darkTheme = true) {
                HostPairingQrContent(
                    uiState = stateHolder.value,
                    onGenerateInvitation = {},
                    onCancelInvitation = {},
                    onDismissMessages = {},
                    onOpenHostServer = {},
                    onOpenDeviceRequests = {},
                    onOpenConnectedDevices = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_qr_view").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_pairing_fullscreen_qr_view").assertIsDisplayed()

        // Simulasikan countdown habis saat dialog terbuka
        stateHolder.value = stateHolder.value.copy(invitationRemainingSeconds = 0L)
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodes(hasTestTag("host_pairing_fullscreen_qr_view")).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(composeRule.onAllNodesWithText("QR Code Sudah Kedaluwarsa").fetchSemanticsNodes().size >= 2)
        composeRule.onNodeWithTag("host_pairing_fullscreen_generate_button").assertIsDisplayed()

        // Simulasikan Host berhenti saat dialog terbuka
        stateHolder.value = stateHolder.value.copy(
            serverStatus = HostServerStatusSnapshot(state = HostServerState.STOPPED),
            invitationRemainingSeconds = 120L,
        )
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodes(hasTestTag("host_pairing_fullscreen_qr_view")).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(composeRule.onAllNodesWithText("Host Tidak Aktif").fetchSemanticsNodes().size >= 2)
    }
}
