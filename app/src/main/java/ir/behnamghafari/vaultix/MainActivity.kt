package ir.behnamghafari.vaultix

import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import ir.behnamghafari.vaultix.operations.EncryptedOperationResult
import ir.behnamghafari.vaultix.operations.VaultOperationCoordinator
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
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isEncrypting by remember { mutableStateOf(false) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var completedResult by remember { mutableStateOf<EncryptedOperationResult?>(null) }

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
    ) { selectedForDecryption = retainReadPermission(it) }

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
                onClick = { decryptPicker.launch(arrayOf("*/*")) }
            )

            if (isEncrypting) {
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
                            Text("  Encrypting and verifying your file…", color = VaultSilver, fontSize = 13.sp)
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

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = VaultPanel.copy(alpha = 0.72f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text("RECENT ACTIVITY", color = VaultSilver, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Your completed operations will appear here.",
                        color = VaultMuted,
                        fontSize = 12.sp
                    )
                }
            }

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
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = VaultBlue, contentColor = VaultNavy),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(action, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            }
        }
    }
}
