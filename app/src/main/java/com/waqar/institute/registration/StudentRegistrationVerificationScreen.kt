package com.waqar.institute.registration

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CertificateRecord
import com.example.data.model.PortalRole
import com.example.data.model.StudentRecord
import com.example.ui.designsystem.GlassCard
import com.example.ui.designsystem.JetBrainsMono
import com.example.ui.designsystem.LiquidPill
import com.example.ui.designsystem.WciColors
import com.example.util.DocumentExportHelper
import com.example.viewmodel.InstituteUiState
import com.example.viewmodel.InstituteViewModel
import com.waqar.institute.certificate.CertificateQrGenerator

/**
 * Dedicated Admin Portal section:
 * STUDENT REGISTRATION & VERIFICATION MANAGEMENT (`M30_REGISTRATION_VERIFICATION`).
 *
 * Provides:
 * - Automatic 12-digit permanent registration number backfill & inspection
 * - Indexed search across 100,000+ students by Registration Number, Name, or Phone
 * - Digital Student ID Card activation/deactivation/suspension + PDF export with live QR
 * - Certificate issuance, revocation, validity update, and live scannable QR generation
 * - One-click public verification URL copy & browser preview
 * - Enabled SSC Register CSV Export
 */
@Composable
fun StudentRegistrationVerificationScreen(
    state: InstituteUiState,
    viewModel: InstituteViewModel
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val isAdmin = state.activePortalRole == PortalRole.ADMIN

    if (!isAdmin) {
        Box(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Admin Access Required",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = WciColors.dangerColor,
                        fontWeight = FontWeight.Bold
                    )
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Student Registration & Verification Management is restricted to Institute Administrators.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = WciColors.textSecondary)
                )
            }
        }
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Students & Digital IDs, 1 = Certificates & QR
    var searchQuery by remember { mutableStateOf("") }
    var serverSearchResults by remember { mutableStateOf<List<StudentRecord>?>(null) }
    var isSearchingCloud by remember { mutableStateOf(false) }
    var visibleCount by remember { mutableIntStateOf(20) }

    var qrModalTitle by remember { mutableStateOf<String?>(null) }
    var qrModalSubtitle by remember { mutableStateOf("") }
    var qrModalPrimaryUrl by remember { mutableStateOf("") }
    var qrModalAltUrl by remember { mutableStateOf("") }

    var validityEditCert by remember { mutableStateOf<CertificateRecord?>(null) }
    var validityDraftDate by remember { mutableStateOf("") }

    var issueForStudent by remember { mutableStateOf<StudentRecord?>(null) }
    var issueTitleDraft by remember { mutableStateOf("Diploma of Completion") }
    var issueGradeDraft by remember { mutableStateOf("A+") }
    var issueMarksDraft by remember { mutableStateOf("92") }
    var issueTotalMarksDraft by remember { mutableStateOf("100") }
    var issueValidityDraft by remember { mutableStateOf(StudentRegistrationManager.defaultValidityDateIso(5)) }

    val missingRegCount = remember(state.students) {
        state.students.count { !StudentRegistrationManager.isValid12DigitRegistrationNumber(it.registrationNumber) }
    }

    val displayedStudents = remember(state.students, searchQuery, serverSearchResults) {
        val base = serverSearchResults ?: state.students
        val q = searchQuery.trim()
        if (q.isBlank()) base
        else base.filter { s ->
            s.registrationNumber.contains(q, ignoreCase = true) ||
                s.fullName.contains(q, ignoreCase = true) ||
                s.phone.contains(q, ignoreCase = true) ||
                s.enrollmentNo.contains(q, ignoreCase = true) ||
                s.courseName.contains(q, ignoreCase = true)
        }
    }

    val displayedCertificates = remember(state.certificates, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) state.certificates
        else state.certificates.filter { c ->
            c.serialNo.contains(q, ignoreCase = true) ||
                c.registrationNumber.contains(q, ignoreCase = true) ||
                c.studentName.contains(q, ignoreCase = true) ||
                c.courseName.contains(q, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("registration_verification_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Student Registration & Verification",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = WciColors.textPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        )
                        Text(
                            text = "12-Digit Permanent IDs • Digital ID Cards • Live Certificate QR Verification",
                            style = MaterialTheme.typography.bodySmall.copy(color = WciColors.textSecondary)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = "Verified Registry",
                        tint = WciColors.successColor,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricChipBox(
                        label = "Students",
                        value = "${state.students.size}",
                        color = WciColors.infoColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipBox(
                        label = "12-Digit Assigned",
                        value = "${state.students.size - missingRegCount}",
                        color = WciColors.successColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricChipBox(
                        label = "Certificates",
                        value = "${state.certificates.size}",
                        color = WciColors.PurpleVibrant,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.backfillMissingRegistrationNumbers() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reg_mgmt_backfill_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = WciColors.infoColor)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (missingRegCount > 0) "Assign $missingRegCount Missing IDs" else "Sync All IDs",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = {
                            DocumentExportHelper.exportAndShareSscReportCsv(
                                context = context,
                                students = state.students,
                                certificates = state.certificates
                            )
                        },
                        enabled = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reg_mgmt_ssc_export_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = WciColors.successColor)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("SSC Export", maxLines = 1)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiquidPill(
                    text = "Students & Digital IDs (${state.students.size})",
                    selected = selectedTab == 0,
                    icon = Icons.Default.Badge,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier.weight(1f),
                    testTag = "reg_tab_students"
                )
                LiquidPill(
                    text = "Certificates & QR (${state.certificates.size})",
                    selected = selectedTab == 1,
                    icon = Icons.Default.QrCode2,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier.weight(1f),
                    testTag = "reg_tab_certificates"
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        if (it.isBlank()) serverSearchResults = null
                    },
                    label = { Text("Search 12-Digit Reg No, Name, Phone or Serial") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reg_mgmt_search_input")
                )
                Button(
                    onClick = {
                        val q = searchQuery.trim()
                        if (q.isNotBlank()) {
                            isSearchingCloud = true
                            viewModel.searchStudentsServerSide(q) { results ->
                                serverSearchResults = results
                                isSearchingCloud = false
                            }
                        } else {
                            serverSearchResults = null
                        }
                    },
                    modifier = Modifier.testTag("reg_mgmt_cloud_search_btn")
                ) {
                    Text(if (isSearchingCloud) "..." else "Cloud")
                }
            }
        }

        if (selectedTab == 0) {
            val pagedStudents = displayedStudents.take(visibleCount)
            if (pagedStudents.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No matching student registration records found.",
                            style = MaterialTheme.typography.bodyMedium.copy(color = WciColors.textSecondary)
                        )
                    }
                }
            } else {
                items(pagedStudents, key = { it.id }) { student ->
                    val regNo = student.registrationNumber
                    val hasValidReg = StudentRegistrationManager.isValid12DigitRegistrationNumber(regNo)
                    val idEffectiveStatus = StudentRegistrationManager.resolveEffectiveStudentIdStatus(student)
                    val idVerifyUrl = CertificateQrGenerator.buildDigitalIdVerifyUrl(regNo.ifBlank { student.id })
                    val statusColor = when (idEffectiveStatus) {
                        "ACTIVE STUDENT" -> WciColors.successColor
                        "SUSPENDED" -> WciColors.dangerColor
                        "EXPIRED" -> WciColors.warningColor
                        else -> WciColors.textMuted
                    }

                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = student.fullName,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = WciColors.textPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = "${student.courseName} • ${student.semesterOrSession.ifBlank { "2026-2027" }}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = WciColors.textSecondary)
                                )
                            }
                            Surface(
                                color = statusColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = idEffectiveStatus,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = statusColor,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WciColors.infoColor.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "12-DIGIT REGISTRATION NUMBER",
                                    style = MaterialTheme.typography.labelSmall.copy(color = WciColors.textMuted)
                                )
                                Text(
                                    text = if (hasValidReg) regNo else "Not Assigned Yet (Tap Assign)",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMono,
                                        color = if (hasValidReg) WciColors.infoColor else WciColors.warningColor,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                )
                            }
                            if (hasValidReg) {
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(regNo))
                                        viewModel.postMessage("Copied Registration No: $regNo")
                                    },
                                    modifier = Modifier.testTag("copy_reg_no_${student.id}")
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy Registration Number",
                                        tint = WciColors.infoColor
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Roll: ${student.enrollmentNo}  |  Enrolled: ${student.enrollmentDateIso.ifBlank { "—" }}  |  ID Valid: ${student.idCardValidityDateIso.ifBlank { "—" }}",
                            style = MaterialTheme.typography.labelSmall.copy(color = WciColors.textSecondary)
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    qrModalTitle = "Digital Student ID QR"
                                    qrModalSubtitle = "${student.fullName} • Reg: ${regNo.ifBlank { student.id }}"
                                    qrModalPrimaryUrl = idVerifyUrl
                                    qrModalAltUrl = if (hasValidReg) CertificateQrGenerator.buildStudentVerifyUrl(regNo) else ""
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("ID QR", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    DocumentExportHelper.exportAndShareDigitalIdCardPdf(
                                        context = context,
                                        instituteName = state.preferences.instituteName,
                                        instituteBranch = state.preferences.instituteBranch,
                                        student = student
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("ID PDF", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    issueForStudent = student
                                    issueTitleDraft = "Diploma of Completion — ${student.courseName}"
                                    issueGradeDraft = "A+"
                                    issueMarksDraft = "92"
                                    issueTotalMarksDraft = "100"
                                    issueValidityDraft = StudentRegistrationManager.defaultValidityDateIso(5)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("Issue Cert", maxLines = 1)
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val isCurrentlyActive = idEffectiveStatus == "ACTIVE STUDENT"
                            TextButton(
                                onClick = {
                                    viewModel.setStudentDigitalIdStatus(
                                        student = student,
                                        newDigitalIdStatus = if (isCurrentlyActive) "INACTIVE" else "ACTIVE",
                                        newStudentStatus = if (isCurrentlyActive) "INACTIVE" else "ACTIVE"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isCurrentlyActive) "Deactivate ID" else "Activate ID")
                            }
                            TextButton(
                                onClick = {
                                    viewModel.setStudentDigitalIdStatus(
                                        student = student,
                                        newDigitalIdStatus = "SUSPENDED",
                                        newStudentStatus = "SUSPENDED"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Suspend", color = WciColors.dangerColor)
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(idVerifyUrl)))
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Preview")
                            }
                        }
                    }
                }
                if (displayedStudents.size > visibleCount) {
                    item {
                        OutlinedButton(
                            onClick = { visibleCount += 25 },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Load Next 25 Students (${visibleCount}/${displayedStudents.size})")
                        }
                    }
                }
            }
        } else {
            if (displayedCertificates.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No certificates issued yet. Switch to 'Students & Digital IDs' tab and tap 'Issue Cert'.",
                            style = MaterialTheme.typography.bodyMedium.copy(color = WciColors.textSecondary)
                        )
                    }
                }
            } else {
                items(displayedCertificates, key = { it.id }) { cert ->
                    val effStatus = StudentRegistrationManager.resolveEffectiveCertificateStatus(cert)
                    val certUrl = CertificateQrGenerator.buildOfficialCertificateVerifyUrl(cert.serialNo.ifBlank { cert.id })
                    val queryUrl = CertificateQrGenerator.buildQueryCertificateVerifyUrl(cert.serialNo.ifBlank { cert.id })
                    val badgeColor = when (effStatus) {
                        "VERIFIED" -> WciColors.successColor
                        "REVOKED" -> WciColors.dangerColor
                        else -> WciColors.warningColor
                    }

                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cert.serialNo,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        color = WciColors.infoColor,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                )
                                Text(
                                    text = "${cert.studentName} • ${cert.courseName}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = WciColors.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }
                            Surface(
                                color = badgeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = effStatus,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = badgeColor,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = buildString {
                                if (cert.registrationNumber.isNotBlank()) append("Reg: ${cert.registrationNumber}  •  ")
                                append("Grade: ${cert.grade}")
                                if (cert.percentage > 0.0) append(" (${cert.percentage}%)")
                                append("  •  Issued: ${cert.issueDateIso}")
                                if (cert.validityDateIso.isNotBlank()) append("  •  Valid: ${cert.validityDateIso}")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(color = WciColors.textSecondary)
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = {
                                    qrModalTitle = "Certificate Verification QR"
                                    qrModalSubtitle = "${cert.serialNo} • ${cert.studentName}"
                                    qrModalPrimaryUrl = queryUrl
                                    qrModalAltUrl = certUrl
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("cert_generate_qr_${cert.serialNo}"),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Generate QR", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    DocumentExportHelper.exportAndShareCertificatePdf(
                                        context = context,
                                        instituteName = state.preferences.instituteName,
                                        cert = cert
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF", maxLines = 1)
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    viewModel.setCertificateRevokedStatus(cert, !cert.revoked)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (cert.revoked) "Restore Verified" else "Revoke",
                                    color = if (cert.revoked) WciColors.successColor else WciColors.dangerColor
                                )
                            }
                            TextButton(
                                onClick = {
                                    validityEditCert = cert
                                    validityDraftDate = cert.validityDateIso.ifBlank {
                                        StudentRegistrationManager.defaultValidityDateIso(5)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Validity Date")
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(certUrl)))
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Live Link")
                            }
                        }
                    }
                }
            }
        }
    }

    // Scannable QR Preview Dialog (used for both Certificate QR & Digital Student ID QR)
    if (qrModalTitle != null) {
        VerificationQrModalDialog(
            title = qrModalTitle!!,
            subtitle = qrModalSubtitle,
            primaryUrl = qrModalPrimaryUrl,
            alternateUrl = qrModalAltUrl,
            onCopy = { url ->
                clipboard.setText(AnnotatedString(url))
                viewModel.postMessage("Copied verification URL to clipboard")
            },
            onOpenBrowser = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
            onDismiss = { qrModalTitle = null }
        )
    }

    // Update Certificate Validity Date Dialog
    if (validityEditCert != null) {
        val target = validityEditCert!!
        AlertDialog(
            onDismissRequest = { validityEditCert = null },
            title = { Text("Update Certificate Validity") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${target.serialNo} • ${target.studentName}",
                        style = MaterialTheme.typography.bodySmall.copy(color = WciColors.textSecondary)
                    )
                    OutlinedTextField(
                        value = validityDraftDate,
                        onValueChange = { validityDraftDate = it },
                        label = { Text("Validity Date (YYYY-MM-DD, blank = lifetime)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateCertificateValidity(target, validityDraftDate)
                    validityEditCert = null
                }) {
                    Text("Save Validity")
                }
            },
            dismissButton = {
                TextButton(onClick = { validityEditCert = null }) { Text("Cancel") }
            }
        )
    }

    // Issue Certificate for Student Dialog
    if (issueForStudent != null) {
        val stu = issueForStudent!!
        AlertDialog(
            onDismissRequest = { issueForStudent = null },
            title = { Text("Issue Live Verifiable Certificate") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${stu.fullName} (Reg: ${stu.registrationNumber.ifBlank { stu.enrollmentNo }})",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMono,
                            color = WciColors.infoColor
                        )
                    )
                    OutlinedTextField(
                        value = issueTitleDraft,
                        onValueChange = { issueTitleDraft = it },
                        label = { Text("Certificate Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = issueMarksDraft,
                            onValueChange = { issueMarksDraft = it.filter(Char::isDigit) },
                            label = { Text("Marks") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = issueTotalMarksDraft,
                            onValueChange = { issueTotalMarksDraft = it.filter(Char::isDigit) },
                            label = { Text("Total") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = issueGradeDraft,
                            onValueChange = { issueGradeDraft = it },
                            label = { Text("Grade") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = issueValidityDraft,
                        onValueChange = { issueValidityDraft = it },
                        label = { Text("Validity Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = issueMarksDraft.toIntOrNull() ?: 90
                    val t = (issueTotalMarksDraft.toIntOrNull() ?: 100).coerceAtLeast(1)
                    val pct = kotlin.math.round((m.toDouble() * 10000.0) / t.toDouble()) / 100.0
                    viewModel.issueCertificate(
                        certType = "DIPLOMA",
                        studentId = stu.id,
                        studentName = stu.fullName,
                        courseName = stu.courseName,
                        grade = issueGradeDraft.ifBlank { "A+" },
                        enrollmentNo = stu.enrollmentNo,
                        certificateTitle = issueTitleDraft,
                        validityDateIso = issueValidityDraft,
                        marksObtained = m,
                        totalMarks = t,
                        percentage = pct
                    )
                    issueForStudent = null
                    selectedTab = 1
                }) {
                    Text("Issue & Publish")
                }
            },
            dismissButton = {
                TextButton(onClick = { issueForStudent = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MetricChipBox(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMono,
                color = color,
                fontWeight = FontWeight.ExtraBold
            )
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = WciColors.textSecondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Reusable live scannable ISO/IEC 18004 QR Code Modal shared between Admin Dashboard
 * (`Generate QR`) and Student Registration & Verification Management.
 */
@Composable
fun VerificationQrModalDialog(
    title: String,
    subtitle: String,
    primaryUrl: String,
    alternateUrl: String = "",
    onCopy: (String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val qrMatrix = remember(primaryUrl) {
        CertificateQrGenerator.generateScannableQrMatrix(primaryUrl)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = WciColors.textSecondary)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(216.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .border(2.dp, Color(0xFF0F3D91), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                        .testTag("generated_qr_canvas_box"),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val count = qrMatrix.size
                        if (count > 0) {
                            val cellW = size.width / count
                            val cellH = size.height / count
                            for (r in 0 until count) {
                                for (c in 0 until count) {
                                    if (qrMatrix[r][c]) {
                                        drawRect(
                                            color = Color(0xFF0A1941),
                                            topLeft = Offset(c * cellW, r * cellH),
                                            size = Size(cellW + 0.5f, cellH + 0.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = primaryUrl,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        color = WciColors.infoColor
                    ),
                    modifier = Modifier.testTag("generated_qr_url_text")
                )
                if (alternateUrl.isNotBlank() && alternateUrl != primaryUrl) {
                    HorizontalDivider(color = WciColors.glassBorderSubtleColor)
                    Text(
                        text = "Direct Route: $alternateUrl",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            color = WciColors.textMuted
                        )
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onCopy(primaryUrl) },
                    modifier = Modifier.testTag("qr_modal_copy_url_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy URL")
                }
                Button(
                    onClick = { onOpenBrowser(primaryUrl) },
                    modifier = Modifier.testTag("qr_modal_open_portal_button")
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
