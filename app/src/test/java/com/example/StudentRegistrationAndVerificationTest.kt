package com.example

import com.example.data.model.CertificateRecord
import com.example.data.model.PortalRole
import com.example.data.model.StudentRecord
import com.example.ui.portal.AllDrawerDestinations
import com.example.ui.portal.allowedDrawerDestinationsForRole
import com.waqar.institute.certificate.CertificateQrGenerator
import com.waqar.institute.navigation.AppDrawer
import com.waqar.institute.registration.StudentRegistrationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudentRegistrationAndVerificationTest {

    @Test
    fun registrationNumberGenerator_producesExact12Digits_uniqueAcrossConcurrentAllocations() {
        val reserved = Collections.synchronizedSet(HashSet<String>())
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (1..1200).map {
                Callable {
                    StudentRegistrationManager.allocateUniqueFromReservationSet(reserved).getOrThrow()
                }
            }
            val allocated = pool.invokeAll(tasks).map { it.get() }
            assertEquals(1200, allocated.size)
            assertEquals(1200, allocated.toSet().size)
            allocated.forEach { regNo ->
                assertTrue("Expected 12 numeric digits, got: $regNo", StudentRegistrationManager.isValid12DigitRegistrationNumber(regNo))
                assertEquals(12, regNo.length)
                assertNotEquals('0', regNo.first())
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun registrationNumberValidator_rejectsMalformedAndNon12DigitInputs() {
        assertTrue(StudentRegistrationManager.isValid12DigitRegistrationNumber("482917305641"))
        assertFalse(StudentRegistrationManager.isValid12DigitRegistrationNumber("12345678901"))   // 11 digits
        assertFalse(StudentRegistrationManager.isValid12DigitRegistrationNumber("1234567890123")) // 13 digits
        assertFalse(StudentRegistrationManager.isValid12DigitRegistrationNumber("48291730564A"))  // non-numeric
        assertFalse(StudentRegistrationManager.isValid12DigitRegistrationNumber(""))
    }

    @Test
    fun registrationNumberAllocator_handlesExhaustionSafelyWithoutInfiniteLoop() {
        val fullSet = mutableSetOf("482917305641")
        val res = StudentRegistrationManager.allocateUniqueFromReservationSet(
            reservedNumbers = fullSet,
            maxAttempts = 5,
            candidateSupplier = { "482917305641" }
        )
        assertTrue("Expected safe failure when retry budget is exhausted", res.isFailure)
    }

    @Test
    fun publicStudentVerificationProjection_strictlyExcludesAllPrivatePiiFields() {
        val student = StudentRecord(
            id = "stu_991122",
            enrollmentNo = "WCI-2026-901",
            registrationNumber = "482917305641",
            fullName = "Aarav Sharma",
            email = "private.aarav@example.com",
            phone = "+919876543210",
            guardianName = "Rajesh Sharma",
            guardianPhone = "+919876500000",
            courseName = "ADCA",
            batchName = "Morning Batch",
            status = "ACTIVE",
            totalFeePaise = 1200000L,
            paidFeePaise = 800000L,
            photoUri = "https://example.com/photo.jpg",
            attachmentName = "aadhaar_private.pdf",
            enrollmentDateIso = "2026-01-15",
            semesterOrSession = "Semester 2 (2026-2027)",
            digitalIdStatus = "ACTIVE",
            idCardValidityDateIso = "2027-01-15",
            ownerUid = "admin_uid_123"
        )
        val publicMap = StudentRegistrationManager.buildPublicStudentVerificationMap(student)
        assertEquals("482917305641", publicMap["registrationNumber"])
        assertEquals("Aarav Sharma", publicMap["fullName"])
        assertEquals("aarav sharma", publicMap["fullNameLower"])
        assertEquals("ADCA", publicMap["courseName"])
        assertEquals("ACTIVE", publicMap["digitalIdStatus"])

        // Zero-PII assertion
        StudentRegistrationManager.FORBIDDEN_PUBLIC_PII_KEYS.forEach { forbidden ->
            assertFalse("Public projection leaked forbidden PII key: $forbidden", publicMap.containsKey(forbidden))
        }
        val serialized = publicMap.values.joinToString("|")
        assertFalse(serialized.contains("9876543210"))
        assertFalse(serialized.contains("private.aarav@example.com"))
        assertFalse(serialized.contains("aadhaar_private.pdf"))
    }

    @Test
    fun statusResolvers_computeLiveCertificateAndDigitalIdStatesAccurately() {
        val validCert = CertificateRecord(
            id = "WCI-CERT-2026-10001",
            serialNo = "WCI-CERT-2026-10001",
            registrationNumber = "482917305641",
            studentName = "Aarav Sharma",
            courseName = "ADCA",
            grade = "A+",
            issueDateIso = "2026-01-15",
            validityDateIso = "2030-01-15",
            revoked = false
        )
        assertEquals("VERIFIED", StudentRegistrationManager.resolveEffectiveCertificateStatus(validCert, "2026-11-27"))
        assertEquals(
            "EXPIRED",
            StudentRegistrationManager.resolveEffectiveCertificateStatus(validCert.copy(validityDateIso = "2026-01-01"), "2026-11-27")
        )
        assertEquals(
            "REVOKED",
            StudentRegistrationManager.resolveEffectiveCertificateStatus(validCert.copy(revoked = true), "2026-11-27")
        )

        val activeStudent = StudentRecord(
            id = "stu_1",
            registrationNumber = "482917305641",
            fullName = "Aarav Sharma",
            status = "ACTIVE",
            digitalIdStatus = "ACTIVE",
            idCardValidityDateIso = "2027-12-31"
        )
        assertEquals("ACTIVE STUDENT", StudentRegistrationManager.resolveEffectiveStudentIdStatus(activeStudent, "2026-11-27"))
        assertEquals("INACTIVE", StudentRegistrationManager.resolveEffectiveStudentIdStatus(activeStudent.copy(digitalIdStatus = "INACTIVE"), "2026-11-27"))
        assertEquals("SUSPENDED", StudentRegistrationManager.resolveEffectiveStudentIdStatus(activeStudent.copy(status = "SUSPENDED"), "2026-11-27"))
        assertEquals("EXPIRED", StudentRegistrationManager.resolveEffectiveStudentIdStatus(activeStudent.copy(idCardValidityDateIso = "2025-12-31"), "2026-11-27"))
    }

    @Test
    fun qrUrlBuilders_generateCleanPiiFreeLinksAndValidQrMatrices() {
        val serial = "WCI-CERT-2026-88421"
        val regNo = "482917305641"

        val queryUrl = CertificateQrGenerator.buildQueryCertificateVerifyUrl(serial)
        val certPathUrl = CertificateQrGenerator.buildOfficialCertificateVerifyUrl(serial)
        val idUrl = CertificateQrGenerator.buildDigitalIdVerifyUrl(regNo)
        val stuUrl = CertificateQrGenerator.buildStudentVerifyUrl(regNo)

        assertEquals("https://gen-lang-client-0309263247.web.app/verify?cert_id=WCI-CERT-2026-88421", queryUrl)
        assertEquals("https://gen-lang-client-0309263247.web.app/verify/certificate/WCI-CERT-2026-88421", certPathUrl)
        assertEquals("https://gen-lang-client-0309263247.web.app/verify/id/482917305641", idUrl)
        assertEquals("https://gen-lang-client-0309263247.web.app/verify/student/482917305641", stuUrl)

        listOf(queryUrl, certPathUrl, idUrl, stuUrl).forEach { url ->
            val matrix = CertificateQrGenerator.generateScannableQrMatrix(url)
            assertTrue("QR matrix must be at least 21x21", matrix.size >= 21)
            assertEquals(matrix.size, matrix[0].size)
        }
    }

    @Test
    fun sscCsvExport_includes12DigitRegNoAndNeutralizesFormulaInjection() {
        val stu = StudentRecord(
            id = "stu_csv1",
            enrollmentNo = "WCI-2026-01",
            registrationNumber = "482917305641",
            fullName = "=cmd|' /C calc'!A0",
            courseName = "ADCA",
            batchName = "Morning",
            status = "ACTIVE",
            digitalIdStatus = "ACTIVE",
            enrollmentDateIso = "2026-01-10",
            idCardValidityDateIso = "2027-01-10"
        )
        val cert = CertificateRecord(
            id = "WCI-CERT-2026-11111",
            serialNo = "WCI-CERT-2026-11111",
            registrationNumber = "482917305641",
            studentId = "stu_csv1",
            studentName = stu.fullName,
            courseName = "ADCA",
            grade = "A+",
            percentage = 94.5,
            issueDateIso = "2026-06-01"
        )
        val csv = StudentRegistrationManager.buildSscCsvContent(listOf(stu), listOf(cert))
        assertTrue(csv.startsWith("RegistrationNumber,EnrollmentNo,FullName,Course,Batch,SemesterSession"))
        assertTrue(csv.contains("482917305641"))
        assertTrue(csv.contains("WCI-CERT-2026-11111"))
        assertTrue(csv.contains("VERIFIED"))
        assertTrue("Formula injection must be neutralized with leading apostrophe", csv.contains("\"'=cmd"))
    }

    @Test
    fun drawerNavigation_exposesRegistrationVerificationAdminOnly_andKeepsTermsLastForAllPortals() {
        assertEquals(AppDrawer.ROUTE_TERMS_AND_CONDITIONS, AllDrawerDestinations.last().routeId)
        val adminRoutes = allowedDrawerDestinationsForRole(PortalRole.ADMIN).map { it.routeId }
        assertTrue(AppDrawer.ROUTE_REGISTRATION_VERIFICATION in adminRoutes)
        assertEquals(AppDrawer.ROUTE_TERMS_AND_CONDITIONS, adminRoutes.last())

        listOf(PortalRole.TEACHER, PortalRole.STUDENT, PortalRole.PARENT).forEach { role ->
            val routes = allowedDrawerDestinationsForRole(role).map { it.routeId }
            assertFalse("Registration management must be Admin-only, leaked to $role", AppDrawer.ROUTE_REGISTRATION_VERIFICATION in routes)
            assertEquals(AppDrawer.ROUTE_TERMS_AND_CONDITIONS, routes.last())
        }
    }
}
