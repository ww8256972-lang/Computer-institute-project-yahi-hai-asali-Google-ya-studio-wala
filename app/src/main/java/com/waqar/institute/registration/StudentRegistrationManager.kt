package com.waqar.institute.registration

import com.example.data.model.CertificateRecord
import com.example.data.model.StudentRecord
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Production Student Registration Number Allocation, Public Verification Projection,
 * Status Resolution, and SSC Export Engine for Waqar Computer Institute (100,000+ Student Scale).
 *
 * Design guarantees:
 * - Exact 12-digit numeric registration numbers (`^[0-9]{12}$`, no leading zero: `100000000000..999999999999`).
 * - Server-authoritative uniqueness enforced via Firestore transaction on `/registrationNumbers/{regNo}`
 *   combined with strict Firestore Security Rules (`allow update, delete: if false`).
 * - Registration numbers are permanent across the student's lifetime and never reused.
 * - Zero PII (no phone, guardianPhone, email, fee, address, or password) ever enters
 *   `/publicStudentVerifications` or `/publicCertificateVerifications`.
 */
object StudentRegistrationManager {

    private val REG_NO_REGEX = Regex("^[0-9]{12}$")
    private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}")
    private const val MIN_12_DIGIT = 100_000_000_000L
    private const val RANGE_12_DIGIT = 900_000_000_000L // 100_000_000_000 .. 999_999_999_999 inclusive
    private val secureRandom = SecureRandom()

    val FORBIDDEN_PUBLIC_PII_KEYS: Set<String> = setOf(
        "phone",
        "guardianPhone",
        "guardianName",
        "email",
        "address",
        "password",
        "passwordHash",
        "passwordSalt",
        "totalFeePaise",
        "paidFeePaise",
        "attachmentName",
        "ownerUid"
    )

    fun isValid12DigitRegistrationNumber(value: String): Boolean {
        return REG_NO_REGEX.matches(value.trim())
    }

    /**
     * Generates a cryptographically strong, unbiased 12-digit candidate in `[100000000000, 999999999999]`.
     */
    fun generateCandidate12DigitNumber(random: SecureRandom = secureRandom): String {
        // Rejection sampling to eliminate modulo bias across the 900-billion range
        val maxUnbiased = (Long.MAX_VALUE / RANGE_12_DIGIT) * RANGE_12_DIGIT
        var raw: Long
        do {
            raw = random.nextLong() and Long.MAX_VALUE
        } while (raw >= maxUnbiased)
        val number = MIN_12_DIGIT + (raw % RANGE_12_DIGIT)
        return number.toString()
    }

    /**
     * Concurrency-safe Firestore transactional allocation of a unique, permanent 12-digit
     * student registration number via `/registrationNumbers/{regNo}`.
     *
     * Handles simultaneous registrations, transaction contention retries, and exhaustion safely.
     */
    suspend fun allocateUnique12DigitRegistrationNumber(
        db: FirebaseFirestore,
        studentId: String,
        allocatedByUid: String,
        maxAttempts: Int = 24
    ): Result<String> {
        val cleanStudentId = studentId.trim()
        val cleanActorUid = allocatedByUid.trim().ifBlank { "admin_system" }
        if (cleanStudentId.isBlank()) {
            return Result.failure(IllegalArgumentException("Student ID is required for registration number allocation."))
        }

        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts.coerceAtLeast(1)) {
            val candidate = generateCandidate12DigitNumber()
            if (!isValid12DigitRegistrationNumber(candidate)) continue
            val regRef = db.collection("registrationNumbers").document(candidate)
            try {
                val allocated = db.runTransaction { tx ->
                    val existing = tx.get(regRef)
                    if (existing.exists()) {
                        null
                    } else {
                        tx.set(
                            regRef,
                            mapOf(
                                "registrationNumber" to candidate,
                                "studentId" to cleanStudentId,
                                "allocatedByUid" to cleanActorUid,
                                "createdAt" to Timestamp.now()
                            )
                        )
                        candidate
                    }
                }.await()
                if (allocated != null && isValid12DigitRegistrationNumber(allocated)) {
                    return Result.success(allocated)
                }
            } catch (e: Exception) {
                lastError = e
                // Brief exponential backoff on contention / transient Firestore abort
                if (attempt < maxAttempts) {
                    delay((attempt * 35L).coerceAtMost(350L))
                }
            }
        }
        return Result.failure(
            lastError ?: IllegalStateException(
                "Registration number allocation exhausted after $maxAttempts attempts. Please retry."
            )
        )
    }

    /**
     * Thread-safe in-memory reservation allocator mirroring the exact Firestore transaction contract,
     * used for deterministic concurrency & exhaustion verification tests.
     */
    fun allocateUniqueFromReservationSet(
        reservedNumbers: MutableSet<String>,
        maxAttempts: Int = 24,
        candidateSupplier: () -> String = { generateCandidate12DigitNumber() }
    ): Result<String> {
        for (attempt in 1..maxAttempts.coerceAtLeast(1)) {
            val candidate = candidateSupplier().trim()
            if (!isValid12DigitRegistrationNumber(candidate)) continue
            synchronized(reservedNumbers) {
                if (reservedNumbers.add(candidate)) {
                    return Result.success(candidate)
                }
            }
        }
        return Result.failure(
            IllegalStateException("Registration number space/retry budget exhausted after $maxAttempts attempts.")
        )
    }

    /**
     * Computes live Certificate Verification Status (`VERIFIED`, `EXPIRED`, `REVOKED`).
     */
    fun resolveEffectiveCertificateStatus(
        cert: CertificateRecord,
        todayIso: String = todayDateIso()
    ): String {
        if (cert.revoked || cert.certificateStatus.equals("REVOKED", ignoreCase = true)) {
            return "REVOKED"
        }
        val validity = cert.validityDateIso.trim()
        if (validity.isNotBlank() && ISO_DATE_REGEX.containsMatchIn(validity)) {
            val validPrefix = validity.take(10)
            if (todayIso.take(10) > validPrefix) {
                return "EXPIRED"
            }
        }
        if (cert.certificateStatus.equals("EXPIRED", ignoreCase = true)) {
            return "EXPIRED"
        }
        return "VERIFIED"
    }

    /**
     * Computes live Digital Student ID Verification Status (`ACTIVE STUDENT`, `INACTIVE`, `SUSPENDED`, `EXPIRED`).
     */
    fun resolveEffectiveStudentIdStatus(
        student: StudentRecord,
        todayIso: String = todayDateIso()
    ): String {
        val acct = student.status.trim().uppercase(Locale.US)
        val idStatus = student.digitalIdStatus.trim().uppercase(Locale.US)
        if (acct == "SUSPENDED" || acct == "SUSPENDED_SECURITY" || idStatus == "SUSPENDED") {
            return "SUSPENDED"
        }
        if (acct == "INACTIVE" || acct == "DROPPED" || idStatus == "INACTIVE") {
            return "INACTIVE"
        }
        val validity = student.idCardValidityDateIso.trim()
        if (validity.isNotBlank() && ISO_DATE_REGEX.containsMatchIn(validity)) {
            val validPrefix = validity.take(10)
            if (todayIso.take(10) > validPrefix) {
                return "EXPIRED"
            }
        }
        if (idStatus == "EXPIRED") {
            return "EXPIRED"
        }
        return "ACTIVE STUDENT"
    }

    /**
     * Builds the strictly public-safe projection written to `/publicStudentVerifications/{regNo}`.
     * NEVER contains phone, guardianPhone, email, fee amounts, passwords, or private attachments.
     */
    fun buildPublicStudentVerificationMap(
        student: StudentRecord,
        instituteName: String = "Waqar Computer Institute",
        instituteBranch: String = "Main Campus • ISO 9001:2015 Certified"
    ): Map<String, Any> {
        val regNo = student.registrationNumber.trim()
        require(isValid12DigitRegistrationNumber(regNo)) {
            "Cannot publish public student verification without a valid 12-digit registration number."
        }
        val normalizedDigitalStatus = when (student.digitalIdStatus.trim().uppercase(Locale.US)) {
            "ACTIVE", "INACTIVE", "SUSPENDED", "EXPIRED" -> student.digitalIdStatus.trim().uppercase(Locale.US)
            else -> "ACTIVE"
        }
        return mapOf(
            "registrationNumber" to regNo,
            "studentId" to student.id.trim(),
            "fullName" to student.fullName.trim(),
            "fullNameLower" to student.fullName.trim().lowercase(Locale.US),
            "photoUri" to student.photoUri.take(90_000),
            "courseName" to student.courseName.trim().ifBlank { "Computer Diploma" },
            "semesterOrSession" to student.semesterOrSession.trim().ifBlank { "2026-2027" },
            "enrollmentDateIso" to student.enrollmentDateIso.trim().ifBlank { todayDateIso() },
            "completionDateIso" to student.completionDateIso.trim(),
            "idCardValidityDateIso" to student.idCardValidityDateIso.trim().ifBlank { defaultValidityDateIso(1) },
            "studentStatus" to student.status.trim().uppercase(Locale.US).ifBlank { "ACTIVE" },
            "digitalIdStatus" to normalizedDigitalStatus,
            "instituteName" to instituteName.trim().ifBlank { "Waqar Computer Institute" },
            "instituteBranch" to instituteBranch.trim().ifBlank { "Main Campus • ISO 9001:2015 Certified" },
            "updatedAt" to Timestamp.now()
        )
    }

    /**
     * Builds the strictly public-safe projection written to `/publicCertificateVerifications/{certificateId}`.
     */
    fun buildPublicCertificateVerificationMap(
        cert: CertificateRecord,
        studentPhotoUri: String = "",
        instituteName: String = "Waqar Computer Institute",
        instituteBranch: String = "Main Campus • ISO 9001:2015 Certified",
        authorizedSignatory: String = "Waqar"
    ): Map<String, Any> {
        val certId = cert.serialNo.trim().ifBlank { cert.id.trim() }
        val resolvedStatus = resolveEffectiveCertificateStatus(cert)
        val totalMarks = cert.totalMarks.coerceAtLeast(1)
        val pct = if (cert.percentage > 0.0) {
            cert.percentage.coerceIn(0.0, 100.0)
        } else if (cert.marksObtained > 0) {
            kotlin.math.round((cert.marksObtained.toDouble() * 10000.0) / totalMarks.toDouble()) / 100.0
        } else {
            when (cert.grade.trim().uppercase(Locale.US)) {
                "A+" -> 95.0
                "A" -> 85.0
                "B+" -> 75.0
                "B" -> 65.0
                "C" -> 50.0
                else -> 80.0
            }
        }
        val map = mutableMapOf<String, Any>(
            "certificateId" to certId,
            "serialNo" to certId,
            "studentId" to cert.studentId.trim(),
            "studentName" to cert.studentName.trim(),
            "studentNameLower" to cert.studentName.trim().lowercase(Locale.US),
            "photoUri" to cert.photoUri.ifBlank { studentPhotoUri }.take(90_000),
            "courseName" to cert.courseName.trim(),
            "certificateTitle" to cert.certificateTitle.ifBlank { "${cert.certType} Certificate" },
            "issueDateIso" to cert.issueDateIso.trim().ifBlank { todayDateIso() },
            "validityDateIso" to cert.validityDateIso.trim(),
            "marksObtained" to cert.marksObtained.coerceAtLeast(0),
            "totalMarks" to totalMarks,
            "percentage" to pct,
            "grade" to cert.grade.trim().ifBlank { "A+" },
            "certificateStatus" to resolvedStatus,
            "revoked" to cert.revoked,
            "verificationHash" to cert.verificationHash.trim(),
            "instituteName" to instituteName.trim().ifBlank { "Waqar Computer Institute" },
            "instituteBranch" to instituteBranch.trim().ifBlank { "Main Campus • ISO 9001:2015 Certified" },
            "authorizedSignatory" to authorizedSignatory.trim().ifBlank { "Waqar" },
            "updatedAt" to Timestamp.now()
        )
        if (isValid12DigitRegistrationNumber(cert.registrationNumber)) {
            map["registrationNumber"] = cert.registrationNumber.trim()
        }
        return map
    }

    /**
     * Generates a formula-injection-safe SSC (Student Status & Certificate) CSV export payload
     * containing the 12-digit Registration Number, Student details, Digital ID status, and linked Certificate status.
     */
    fun buildSscCsvContent(
        students: List<StudentRecord>,
        certificates: List<CertificateRecord>
    ): String {
        val header = listOf(
            "RegistrationNumber",
            "EnrollmentNo",
            "FullName",
            "Course",
            "Batch",
            "SemesterSession",
            "EnrollmentDate",
            "StudentStatus",
            "DigitalIdStatus",
            "IdValidityDate",
            "CertificateSerial",
            "CertificateStatus",
            "Grade",
            "Percentage"
        ).joinToString(",")

        val certsByStudent = certificates.groupBy { it.studentId.lowercase(Locale.US) }
        val certsByReg = certificates
            .filter { it.registrationNumber.isNotBlank() }
            .groupBy { it.registrationNumber.trim() }

        val rows = students.map { s ->
            val linkedCert = (if (s.registrationNumber.isNotBlank()) certsByReg[s.registrationNumber.trim()]?.firstOrNull() else null)
                ?: certsByStudent[s.id.lowercase(Locale.US)]?.firstOrNull()
                ?: certsByStudent[s.enrollmentNo.lowercase(Locale.US)]?.firstOrNull()
            val certStatus = linkedCert?.let { resolveEffectiveCertificateStatus(it) } ?: "NOT_ISSUED"
            val pctStr = linkedCert?.let {
                if (it.percentage > 0.0) String.format(Locale.US, "%.2f", it.percentage) else ""
            } ?: ""
            listOf(
                sanitizeCsvCell(s.registrationNumber.ifBlank { "PENDING" }),
                sanitizeCsvCell(s.enrollmentNo),
                sanitizeCsvCell(s.fullName, quoteAlways = true),
                sanitizeCsvCell(s.courseName, quoteAlways = true),
                sanitizeCsvCell(s.batchName, quoteAlways = true),
                sanitizeCsvCell(s.semesterOrSession.ifBlank { "2026-2027" }),
                sanitizeCsvCell(s.enrollmentDateIso),
                sanitizeCsvCell(s.status),
                sanitizeCsvCell(resolveEffectiveStudentIdStatus(s)),
                sanitizeCsvCell(s.idCardValidityDateIso),
                sanitizeCsvCell(linkedCert?.serialNo.orEmpty()),
                sanitizeCsvCell(certStatus),
                sanitizeCsvCell(linkedCert?.grade.orEmpty()),
                sanitizeCsvCell(pctStr)
            ).joinToString(",")
        }
        return if (rows.isEmpty()) "$header\n" else "$header\n${rows.joinToString("\n")}\n"
    }

    fun sanitizeCsvCell(raw: String, quoteAlways: Boolean = false): String {
        val trimmed = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
        val neutralized = if (trimmed.isNotEmpty() && trimmed[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$trimmed"
        } else {
            trimmed
        }
        val escaped = neutralized.replace("\"", "\"\"")
        return if (quoteAlways || escaped.contains(',') || escaped.contains('"')) {
            "\"$escaped\""
        } else {
            escaped
        }
    }

    fun todayDateIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun defaultValidityDateIso(yearsAhead: Int = 1): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.YEAR, yearsAhead.coerceAtLeast(1))
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }
}
