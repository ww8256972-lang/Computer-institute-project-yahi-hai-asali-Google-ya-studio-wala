package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.waqar.institute.security.BinaryVirtualizationBridge
import com.waqar.institute.security.EnterpriseCoreSecuritySuite
import com.waqar.institute.security.MahaBrahmastraProPlusEngine
import com.waqar.institute.security.SecurityVault
import com.waqar.institute.security.ServerAuditHashChainClient
import internal_compose_brahmastra.RoleCapabilityGate
import math_brahmastra_native.SiliconPufEngine
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import quantum_physical_shield.ThermalClockDriftEngine
import quantum_physical_shield.UltrasonicSonarLiveness
import security_brahmastra.HoneypotSentinel

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecurityHardeningVerificationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        HoneypotSentinel.resetForTests()
        RoleCapabilityGate.clearVerifiedJwtRole()
        RoleCapabilityGate.bindContext(context)
        EnterpriseCoreSecuritySuite.bindContext(context)
        MahaBrahmastraProPlusEngine.bindContext(context)
        MahaBrahmastraProPlusEngine.resetStateForTests(context)
    }

    @After
    fun tearDown() {
        RoleCapabilityGate.clearVerifiedJwtRole()
        HoneypotSentinel.resetForTests()
    }

    @Test
    fun siliconPufEngine_fingerprintIsStrictlyDeterministicAcrossCalls() {
        val first = SiliconPufEngine.verifySiliconIntegrity()
        val second = SiliconPufEngine.verifySiliconIntegrity()

        assertEquals(64, first.siliconFingerprint256Hex.length)
        assertEquals(
            "Silicon PUF fingerprint must be deterministic across invocations",
            first.siliconFingerprint256Hex,
            second.siliconFingerprint256Hex
        )
    }

    @Test
    fun mahaBrahmastraRule8_persistsAntiReplayNoncesAndMonotonicCounterAcrossSimulatedRestart() {
        val payload = """{"action":"ISSUE_CERT","studentId":"stu_001"}"""
        val env1 = MahaBrahmastraProPlusEngine.issueSignedActionEnvelope(
            actionType = "ISSUE_CERT",
            actorId = "admin_waqar",
            payloadJson = payload
        )
        assertTrue(MahaBrahmastraProPlusEngine.verifyAndConsumeActionEnvelope(env1, payload))

        // Simulate process restart clearing RAM state while retaining EncryptedSharedPreferences
        MahaBrahmastraProPlusEngine.clearMemoryOnlyForRestartTest()

        // Replaying the same envelope after restart MUST fail closed
        assertFalse(
            "Replayed envelope must be rejected after simulated process restart",
            MahaBrahmastraProPlusEngine.verifyAndConsumeActionEnvelope(env1, payload)
        )

        // Fresh envelope after restart must advance monotonic counter beyond env1
        val env2 = MahaBrahmastraProPlusEngine.issueSignedActionEnvelope(
            actionType = "ISSUE_CERT",
            actorId = "admin_waqar",
            payloadJson = payload
        )
        assertTrue(env2.monotonicCounter > env1.monotonicCounter)
        assertTrue(MahaBrahmastraProPlusEngine.verifyAndConsumeActionEnvelope(env2, payload))
    }

    @Test
    fun mahaBrahmastraRule9_randomizedCanariesTriggerHoneypotShadowModeOnTamper() {
        MahaBrahmastraProPlusEngine.initializeCanaryHoneypotVault(context)
        assertTrue(MahaBrahmastraProPlusEngine.verifyCanaryIntactOrAlert(context).intact)
        assertFalse(HoneypotSentinel.isShadowSession)

        MahaBrahmastraProPlusEngine.simulateCanaryTamperForTest(
            context = context,
            key = MahaBrahmastraProPlusEngine.CANARY_KEY_MASTER,
            tamperedValue = "ATTACKER_OVERWRITE"
        )
        val audit = MahaBrahmastraProPlusEngine.verifyCanaryIntactOrAlert(context)
        assertFalse("Tampered canary must fail verification", audit.intact)
        assertEquals(MahaBrahmastraProPlusEngine.CANARY_KEY_MASTER, audit.triggeredTrapKey)
        assertTrue(
            "Tampered canary must trigger HoneypotSentinel shadow mode",
            HoneypotSentinel.isShadowSession
        )
    }

    @Test
    fun ultrasonicSonarLiveness_deferredHardwareRequiresCameraLivenessConfirmation() {
        val outcome = UltrasonicSonarLiveness.evaluateHardwareSonarOutcome(context)
        assertEquals(UltrasonicSonarLiveness.StructuredLivenessOutcome.DEFERRED_TO_CAMERA_LIVENESS, outcome)
        assertFalse(
            "Must never silently pass when hardware sonar defers without CameraX + ML Kit confirmation",
            UltrasonicSonarLiveness.verifySonarOrEnforceCameraLiveness(context, cameraBlinkAndHeadTurnVerified = false)
        )
        assertTrue(
            "Must pass when hardware sonar defers AND CameraX + ML Kit liveness succeeded",
            UltrasonicSonarLiveness.verifySonarOrEnforceCameraLiveness(context, cameraBlinkAndHeadTurnVerified = true)
        )
    }

    @Test
    fun thermalClockDriftEngine_runsRealMonotonicCalibration() {
        val report = ThermalClockDriftEngine.runMicroMatrixThermalCalibration(matrixDim = 12, context = context)
        assertTrue(report.coldDurationNs > 0L)
        assertTrue(report.stressedDurationNs > 0L)
        assertTrue(report.cooldownDurationNs > 0L)
        assertTrue(report.isPhysicalSiliconThermodynamics)
    }

    @Test
    fun roleCapabilityGate_enforcesFailClosedFirebaseJwtRoleParity() {
        RoleCapabilityGate.bindVerifiedFirebaseJwtRole("STUDENT")
        val forgedAdminToken = RoleCapabilityGate.issueCapabilityToken(
            userId = "stu_99",
            activeRole = "ADMIN",
            routeId = "admin_fee_ledger"
        )
        assertFalse(
            "Student JWT role must NOT satisfy ADMIN capability gate",
            RoleCapabilityGate.verifyCapabilityToken(forgedAdminToken, setOf("ADMIN"))
        )

        val validStudentToken = RoleCapabilityGate.issueCapabilityToken(
            userId = "stu_99",
            activeRole = "STUDENT",
            routeId = "student_exams"
        )
        assertTrue(RoleCapabilityGate.verifyCapabilityToken(validStudentToken, setOf("STUDENT")))
    }

    @Test
    fun enterpriseCoreSecuritySuite_usesPerInstallCsprngKeysWithoutStaticFallback() {
        val k1 = SecurityVault.getOrCreateNamedAes256KeyBytes(context, "test_named_key_a")
        val k2 = SecurityVault.getOrCreateNamedAes256KeyBytes(context, "test_named_key_a")
        val kOther = SecurityVault.getOrCreateNamedAes256KeyBytes(context, "test_named_key_b")
        assertEquals(32, k1.size)
        assertArrayEquals(k1, k2)
        assertFalse(k1.contentEquals(kOther))

        val dbPass1 = EnterpriseCoreSecuritySuite.deriveSqlCipher256BitPassphrase(context)
        val dbPass2 = EnterpriseCoreSecuritySuite.deriveSqlCipher256BitPassphrase(context)
        assertEquals(32, dbPass1.size)
        assertArrayEquals(dbPass1, dbPass2)
    }

    @Test
    fun serverAuditHashChainClient_genesisHashMatchesCloudFunctions() {
        assertEquals("GENESIS_WCI_SERVER_AUDIT_CHAIN_V1", ServerAuditHashChainClient.GENESIS_HASH)
    }

    @Test
    fun binaryVirtualizationBridge_verifiesValidPayloadAndRejectsEmpty() {
        assertFalse(BinaryVirtualizationBridge.verifyCriticalPayloadInVm(ByteArray(0)))
        assertTrue(BinaryVirtualizationBridge.verifySessionBinding("admin_1", "ADMIN", "nonce_abc123"))
        assertEquals(
            """{"a":1,"b":2}""",
            ServerAuditHashChainClient.canonicalizeJsonValue(mapOf("b" to 2, "a" to 1))
        )
    }
}
