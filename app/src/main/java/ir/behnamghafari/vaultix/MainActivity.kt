package ir.behnamghafari.vaultix

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.behnamghafari.vaultix.crypto.Vlt1PasswordPolicy
import ir.behnamghafari.vaultix.data.VaultixDatabase
import ir.behnamghafari.vaultix.data.VaultOperationWithItems
import ir.behnamghafari.vaultix.operations.EncryptedOperationResult
import ir.behnamghafari.vaultix.operations.DecryptedOperationResult
import ir.behnamghafari.vaultix.operations.VaultOperationCoordinator
import ir.behnamghafari.vaultix.operations.InterruptedUnlockRecoveryResult
import ir.behnamghafari.vaultix.operations.InterruptedLockRecoveryResult
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val VaultNavy = Color(0xFF071426)
private val VaultPanel = Color(0xFF10243D)
private val VaultBlue = Color(0xFF19B7FF)
private val VaultSilver = Color(0xFFD8E2EF)
private val VaultMuted = Color(0xFF91A4BA)

private data class SelectedDocument(val uri: Uri, val persistedReadPermission: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = VaultBlue,
                    background = VaultNavy,
                    surface = VaultPanel,
                    onPrimary = VaultNavy,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                VaultixHome()
            }
        }
    }
}

@Composable
private fun VaultixHome() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val coordinator = remember(context) {
        VaultOperationCoordinator(
            context = context,
            dao = VaultixDatabase.getInstance(context).vaultOperationDao()
        )
    }

    var selectedForEncryption by remember { mutableStateOf<SelectedDocument?>(null) }
    var selectedForDecryption by remember { mutableStateOf<SelectedDocument?>(null) }
    var showEncryptionDialog by remember { mutableStateOf(false) }
    var showDecryptionDialog by remember { mutableStateOf(false) }
    var decryptPassword by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isEncrypting by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var completedResult by remember { mutableStateOf<EncryptedOperationResult?>(null) }
    var decryptedResult by remember { mutableStateOf<DecryptedOperationResult?>(null) }
    var recoveryNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val recentOperations by remember(coordinator) {
        VaultixDatabase.getInstance(context).vaultOperationDao().observeRecentOperations()
    }.collectAsState(initial = emptyList())

    LaunchedEffect(coordinator) {
        runCatching {
            val unlockOutcomes = coordinator.recoverInterruptedUnlocks()
            val lockOutcomes = coordinator.recoverInterruptedLocks()
            val recoveredUnlocks = unlockOutcomes.count {
                it.second == InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE
            }
            val recoveredLocks = lockOutcomes.count {
                it.second == InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
            }
            val total = unlockOutcomes.size + lockOutcomes.size
            val recovered = recoveredUnlocks + recoveredLocks
            val attention = total - recovered
            when {
                total == 0 -> null
                attention > 0 -> "An interrupted operation needs review. No visible or unverified file was deleted."
                else -> "$recovered interrupted temporary output(s) were safely cleaned. You can retry the operation."
            }?.let { it to (attention == 0) }
        }.onSuccess { recoveryNotice = it }
            .onFailure {
                recoveryNotice = "Recovery could not be completed. Existing files were left untouched." to false
            }
    }

    fun retainReadPermission(uri: Uri?): SelectedDocument? {
        if (uri == null) return null
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }.isSuccess
        return SelectedDocument(uri, persisted)
    }

    val encryptPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) {
        selectedForEncryption = retainReadPermission(it)
        if (it != null) {
            operationError = null
            completedResult = null
            password = ""
            confirmPassword = ""
            showEncryptionDialog = true
        }
    }


    val decryptPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) {
        selectedForDecryption = retainReadPermission(it)
        if (it != null) {
            operationError = null
            completedResult = null
            decryptedResult = null
            decryptPassword = ""
            showDecryptionDialog = true
        }
    }

    fun startEncryption() {
        val selected = selectedForEncryption ?: return
        val assessment = Vlt1PasswordPolicy.assess(password)
        if (!assessment.isValid || password != confirmPassword || isEncrypting) return

        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        password = ""
        confirmPassword = ""
        showEncryptionDialog = false
        operationError = null
        completedResult = null
        isEncrypting = true

        scope.launch {
            try {
                completedResult = coordinator.encryptSelectedDocument(
                    sourceUri = selected.uri,
                    passwordUtf8 = passwordBytes
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                operationError = when (failure) {
                    is SecurityException -> "Vaultix no longer has permission to read this file. Select it again."
                    is IllegalArgumentException -> failure.message ?: "The selected file or password is not valid."
                    is java.io.IOException -> "Storage could not complete the operation. Check available space and try again."
                    else -> "Encryption could not be completed. Your original file has not been changed."
                }
            } finally {
                passwordBytes.fill(0)
                isEncrypting = false
            }
        }
    }


    fun startDecryption() {
        val selected = selectedForDecryption ?: return
        val assessment = Vlt1PasswordPolicy.assess(decryptPassword)
        if (!assessment.isValid || isDecrypting || isEncrypting) return

        val passwordBytes = decryptPassword.toByteArray(Charsets.UTF_8)
        decryptPassword = ""
        showDecryptionDialog = false
        operationError = null
        completedResult = null
        decryptedResult = null
        isDecrypting = true

        scope.launch {
            try {
                decryptedResult = coordinator.decryptSelectedDocument(
                    sourceUri = selected.uri,
                    passwordUtf8 = passwordBytes
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                operationError = when (failure) {
                    is SecurityException -> "Vaultix no longer has permission to read this file. Select it again."
                    is IllegalArgumentException -> "The password is incorrect or the selected file is not a valid VLT1 container."
                    is java.io.IOException -> "Storage could not complete the restore. Check available space and try again."
                    else -> "Decryption could not be completed. No restored file was published."
                }
            } finally {
                passwordBytes.fill(0)
                isDecrypting = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = VaultNavy) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Vaultix", color = VaultSilver, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                    Text("YOUR FILES. YOUR PRIVACY.", color = VaultBlue, fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(VaultPanel, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("⬡", color = VaultBlue, fontSize = 37.sp)
                    Text("✓", color = VaultSilver, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = VaultPanel,
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).background(VaultBlue, CircleShape))
                        Text("  OFFLINE PROTECTION", color = VaultBlue, fontSize = 11.sp, letterSpacing = 1.sp)
                    }
                    Text("Your private vault", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Encrypt files before sharing or keep them protected on your device.",
                        color = VaultMuted,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Text(
                        "No account  •  No cloud  •  Your files stay yours",
                        color = VaultSilver.copy(alpha = 0.78f),
                        fontSize = 11.sp
                    )
                }
            }

            Text("FILE SECURITY", color = VaultMuted, fontSize = 11.sp, letterSpacing = 1.4.sp)

            ActionCard(
                title = "Encrypt a file",
                description = "Create a protected .vltx copy of a document, photo or archive.",
                action = "CHOOSE FILE",
                selected = selectedForEncryption?.uri?.lastPathSegment,
                permissionRetained = selectedForEncryption?.persistedReadPermission,
                enabled = !isEncrypting && !isDecrypting,
                onClick = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        operationError = "Secure output publishing currently requires Android 10 or later."
                    } else {
                        encryptPicker.launch(arrayOf("*/*"))
                    }
                }
            )

            ActionCard(
                title = "Decrypt a file",
                description = "Open a Vaultix .vltx container and restore its original contents.",
                action = "SELECT .VLTX FILE",
                selected = selectedForDecryption?.uri?.lastPathSegment,
                permissionRetained = selectedForDecryption?.persistedReadPermission,
                enabled = !isEncrypting && !isDecrypting,
                onClick = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        operationError = "Secure output publishing currently requires Android 10 or later."
                    } else {
                        decryptPicker.launch(arrayOf("*/*"))
                    }
                }
            )

            if (isEncrypting || isDecrypting) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = VaultPanel,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = VaultBlue,
                                strokeWidth = 2.dp
                            )
                            Text(if (isEncrypting) "  Encrypting and verifying your file…" else "  Decrypting and verifying your file…", color = VaultSilver, fontSize = 13.sp)
                        }
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = VaultBlue,
                            trackColor = VaultNavy
                        )
                        Text(
                            "Keep Vaultix open. The original file is not modified.",
                            color = VaultMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            operationError?.let { message ->
                StatusCard(title = "Operation not completed", message = message, success = false)
            }

            recoveryNotice?.let { (message, safe) ->
                StatusCard(
                    title = if (safe) "Recovery completed" else "Recovery needs attention",
                    message = message,
                    success = safe
                )
            }

            completedResult?.let { result ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = VaultPanel,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("FILE ENCRYPTED AND VERIFIED", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(result.outputDisplayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "The protected copy was saved. Your original file remains unchanged.",
                            color = VaultMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(result.outputUri), "application/octet-stream")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure { operationError = "The encrypted file was saved, but no app could open it." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("OPEN ENCRYPTED FILE")
                        }
                    }
                }
            }


            decryptedResult?.let { result ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = VaultPanel,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("FILE RESTORED AND VERIFIED", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(result.outputDisplayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "The restored file was authenticated and saved. The encrypted source remains unchanged.",
                            color = VaultMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(result.outputUri), "*/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure { operationError = "The restored file was saved, but no app could open it." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("OPEN RESTORED FILE")
                        }
                    }
                }
            }

            OperationHistorySection(operations = recentOperations)

            Text(
                "SECURITY FIRST  •  BUILT FOR ANDROID",
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                color = VaultMuted.copy(alpha = 0.65f),
                fontSize = 9.sp,
                letterSpacing = 1.1.sp,
                textAlign = TextAlign.Center
            )
        }
    }


    if (showDecryptionDialog) {
        DecryptionPasswordDialog(
            fileName = selectedForDecryption?.uri?.lastPathSegment ?: "Encrypted file",
            password = decryptPassword,
            onPasswordChange = { decryptPassword = it },
            onDismiss = {
                decryptPassword = ""
                showDecryptionDialog = false
            },
            onDecrypt = ::startDecryption
        )
    }

    if (showEncryptionDialog) {
        EncryptionPasswordDialog(
            fileName = selectedForEncryption?.uri?.lastPathSegment ?: "Selected file",
            password = password,
            confirmPassword = confirmPassword,
            onPasswordChange = { password = it },
            onConfirmPasswordChange = { confirmPassword = it },
            onDismiss = {
                password = ""
                confirmPassword = ""
                showEncryptionDialog = false
            },
            onEncrypt = ::startEncryption
        )
    }
}

@Composable
private fun EncryptionPasswordDialog(
    fileName: String,
    password: String,
    confirmPassword: String,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onEncrypt: () -> Unit
) {
    val assessment = Vlt1PasswordPolicy.assess(password)
    val passwordsMatch = password == confirmPassword
    val canEncrypt = assessment.isValid && passwordsMatch

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Protect this file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(fileName, color = VaultMuted, fontSize = 12.sp, maxLines = 2)
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Text(
                    text = if (password.isEmpty()) {
                        "Use at least 8 UTF-8 bytes. Passwords are case-sensitive."
                    } else if (!assessment.isValid) {
                        assessment.reason ?: "Password is not valid."
                    } else {
                        "Password strength: ${assessment.strength.name.lowercase()}"
                    },
                    color = if (assessment.isValid) VaultBlue else VaultMuted,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = onConfirmPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Confirm password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (confirmPassword.isNotEmpty() && !passwordsMatch) {
                    Text("Passwords do not match.", color = Color(0xFFFF8A80), fontSize = 11.sp)
                }
                Text(
                    "Vaultix cannot recover a forgotten password. Keep it somewhere safe.",
                    color = VaultMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onEncrypt, enabled = canEncrypt) {
                Text("ENCRYPT FILE")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL") }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
}


@Composable
private fun DecryptionPasswordDialog(
    fileName: String,
    password: String,
    onPasswordChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onDecrypt: () -> Unit
) {
    val assessment = Vlt1PasswordPolicy.assess(password)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock this file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(fileName, color = VaultMuted, fontSize = 12.sp, maxLines = 2)
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Text(
                    "Enter the exact password used when this file was encrypted.",
                    color = VaultMuted,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onDecrypt, enabled = assessment.isValid) {
                Text("DECRYPT FILE")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL") }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
}

@Composable
private fun StatusCard(title: String, message: String, success: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = VaultPanel,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                color = if (success) VaultBlue else Color(0xFFFF8A80),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(message, color = VaultMuted, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun ActionCard(
    title: String,
    description: String,
    action: String,
    selected: String?,
    permissionRetained: Boolean?,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = VaultPanel,
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = VaultMuted, fontSize = 13.sp, lineHeight = 19.sp)
            if (selected != null) {
                Text("Selected: $selected", color = VaultBlue, fontSize = 11.sp, maxLines = 2)
                Text(
                    if (permissionRetained == true) {
                        "Read access retained for future operations"
                    } else {
                        "Access may need to be granted again after leaving the app"
                    },
                    color = VaultMuted,
                    fontSize = 10.sp
                )
            }
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = VaultBlue, contentColor = VaultNavy),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(action, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            }
        }
    }
}

@Composable
private fun OperationHistorySection(operations: List<VaultOperationWithItems>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = VaultPanel.copy(alpha = 0.72f),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("RECENT ACTIVITY", color = VaultSilver, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("${operations.size}/20", color = VaultMuted, fontSize = 10.sp)
            }
            if (operations.isEmpty()) {
                Text(
                    "Your file operations will appear here.",
                    color = VaultMuted,
                    fontSize = 12.sp
                )
            } else {
                operations.forEach { entry ->
                    OperationHistoryItem(entry)
                }
            }
        }
    }
}

@Composable
private fun OperationHistoryItem(entry: VaultOperationWithItems) {
    val operation = entry.operation
    val isSuccess = operation.status == OperationStatus.COMPLETED
    val needsAttention = operation.status == OperationStatus.RECOVERY_REQUIRED ||
        operation.status == OperationStatus.ENCRYPTION_FAILED_RETRYABLE ||
        operation.status == OperationStatus.DECRYPTION_FAILED_RETRYABLE ||
        operation.status == OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE ||
        operation.status == OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE
    val statusColor = when {
        isSuccess -> VaultBlue
        needsAttention -> Color(0xFFFF8A80)
        else -> VaultMuted
    }
    val action = if (operation.type == OperationType.LOCK) "ENCRYPTED" else "DECRYPTED"
    val date = remember(operation.createdAtEpochMs) {
        java.text.SimpleDateFormat("yyyy-MM-dd  HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(operation.createdAtEpochMs))
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (operation.type == OperationType.LOCK) "Encrypt file" else "Decrypt file",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                operation.status.name.replace('_', ' '),
                color = statusColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
        entry.items.forEach { item ->
            Text(item.originalDisplayName, color = VaultSilver, fontSize = 11.sp, maxLines = 1)
        }
        Text(date, color = VaultMuted, fontSize = 9.sp)
    }
}
