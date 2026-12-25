package ir.behnamghafari.vaultix

import android.content.Intent
import android.content.Context
import android.provider.OpenableColumns
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import ir.behnamghafari.vaultix.data.BatchQueueDao
import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.data.BatchQueueEntity
import ir.behnamghafari.vaultix.data.BatchQueueItemEntity
import ir.behnamghafari.vaultix.data.BatchQueueItemStatus
import ir.behnamghafari.vaultix.data.BatchQueueStatus
import ir.behnamghafari.vaultix.data.BatchQueueType
import ir.behnamghafari.vaultix.data.VaultOperationWithItems
import ir.behnamghafari.vaultix.operations.EncryptedOperationResult
import ir.behnamghafari.vaultix.operations.DecryptedOperationResult
import ir.behnamghafari.vaultix.operations.VaultOperationCoordinator
import ir.behnamghafari.vaultix.operations.InterruptedUnlockRecoveryResult
import ir.behnamghafari.vaultix.operations.InterruptedLockRecoveryResult
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.InterruptedSourceDeletionState
import ir.behnamghafari.vaultix.operations.BatchQueueRecoveryPolicy
import ir.behnamghafari.vaultix.operations.BatchQueueResumePolicy
import ir.behnamghafari.vaultix.operations.OperationType
import ir.behnamghafari.vaultix.storage.OutputShareIntentFactory
import ir.behnamghafari.vaultix.storage.OpenDocumentWithWriteAccess
import ir.behnamghafari.vaultix.storage.OpenMultipleDocumentsWithWriteAccess
import ir.behnamghafari.vaultix.storage.PersistedUriGrantPolicy
import ir.behnamghafari.vaultix.storage.PrivateTempRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.util.UUID

private val VaultNavy = Color(0xFF071426)
private val VaultPanel = Color(0xFF10243D)
private val VaultBlue = Color(0xFF19B7FF)
private val VaultSilver = Color(0xFFD8E2EF)
private val VaultMuted = Color(0xFF91A4BA)

private data class SelectedDocument(val uri: Uri, val persistedReadPermission: Boolean, val persistedWritePermission: Boolean)

private fun launchOutputShare(
    context: Context,
    outputUri: String,
    displayName: String,
    mimeType: String
) {
    val sendIntent = OutputShareIntentFactory.create(
        contentResolver = context.contentResolver,
        outputUri = Uri.parse(outputUri),
        displayName = displayName,
        mimeType = mimeType
    )
    context.startActivity(Intent.createChooser(sendIntent, "Share $displayName"))
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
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
    val database = remember(context) { VaultixDatabase.getInstance(context) }
    val operationDao = remember(database) { database.vaultOperationDao() }
    val batchQueueDao = remember(database) { database.batchQueueDao() }
    val coordinator = remember(context, operationDao) {
        VaultOperationCoordinator(context = context, dao = operationDao)
    }

    var selectedForEncryption by remember { mutableStateOf<List<SelectedDocument>>(emptyList()) }
    var selectedForDecryption by remember { mutableStateOf<List<SelectedDocument>>(emptyList()) }
    var showEncryptionDialog by remember { mutableStateOf(false) }
    var showDecryptionDialog by remember { mutableStateOf(false) }
    var decryptPassword by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isEncrypting by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var batchStatus by remember { mutableStateOf<String?>(null) }
    var batchProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var batchFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var completedResult by remember { mutableStateOf<EncryptedOperationResult?>(null) }
    var decryptedResult by remember { mutableStateOf<DecryptedOperationResult?>(null) }
    var recoveryNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var sourceDeletionRecoveryPending by remember { mutableStateOf(false) }
    var selectedHistoryEntry by remember { mutableStateOf<VaultOperationWithItems?>(null) }
    var operationDetailsLoadingId by remember { mutableStateOf<String?>(null) }
    var operationDetailsLoadError by remember { mutableStateOf<String?>(null) }
    var historyQuery by remember { mutableStateOf("") }
    var historyFilter by remember { mutableStateOf("ALL") }
    var resumeBatchId by remember { mutableStateOf<String?>(null) }
    var permissionItemId by remember { mutableStateOf<String?>(null) }
    val homeScrollState = rememberScrollState()

    val recentOperations by remember(coordinator) {
        VaultixDatabase.getInstance(context).vaultOperationDao().observeRecentOperations()
    }.collectAsState(initial = emptyList())

    // Keep interrupted and permission-blocked batches visible after process restart.
    val openBatches by remember(batchQueueDao) {
        batchQueueDao.observeOpenBatches()
    }.collectAsState(initial = emptyList())

    val filteredOperations = remember(recentOperations, historyQuery, historyFilter) {
        val query = historyQuery.trim().lowercase(java.util.Locale.ROOT)
        recentOperations.filter { entry ->
            val operation = entry.operation
            val matchesFilter = when (historyFilter) {
                "ENCRYPT" -> operation.type == OperationType.LOCK
                "DECRYPT" -> operation.type == OperationType.UNLOCK
                "ATTENTION" -> operation.status != OperationStatus.COMPLETED
                else -> true
            }
            val searchable = buildString {
                append(operation.id).append(' ')
                append(operation.errorCode.orEmpty()).append(' ')
                append(operation.status.name).append(' ')
                entry.items.forEach { append(it.originalDisplayName).append(' ') }
            }.lowercase(java.util.Locale.ROOT)
            matchesFilter && (query.isEmpty() || searchable.contains(query))
        }
    }

    LaunchedEffect(coordinator) {
        runCatching {
            val tempCleanup = PrivateTempRecovery(context.filesDir).cleanupStaleFiles()
            val unlockOutcomes = coordinator.recoverInterruptedUnlocks()
            val lockOutcomes = coordinator.recoverInterruptedLocks()
            // These operations require the user's password; startup only surfaces them.
            val sourceDeletionNeedsPassword = coordinator.getInterruptedSourceDeletionOperations()
            sourceDeletionRecoveryPending = sourceDeletionNeedsPassword.isNotEmpty()
            val queueRecovery = reconcileDurableBatchQueues(context, batchQueueDao, operationDao)
            val recoveredUnlocks = unlockOutcomes.count {
                it.second == InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE
            }
            val recoveredLocks = lockOutcomes.count {
                it.second == InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
            }
            val total = unlockOutcomes.size + lockOutcomes.size
            val recovered = recoveredUnlocks + recoveredLocks
            val attention = total - recovered + sourceDeletionNeedsPassword.size
            val messages = buildList {
                if (tempCleanup.deletedFiles > 0) {
                    add("${tempCleanup.deletedFiles} stale private temporary file(s) were removed.")
                }
                if (tempCleanup.hasFailures) {
                    add("Some private temporary files could not be inspected or removed.")
                }
                if (queueRecovery.reviewItems > 0 || queueRecovery.permissionItems > 0) {
                    add("${queueRecovery.reviewItems} queued file(s) need review and ${queueRecovery.permissionItems} need renewed access.")
                }
                if (sourceDeletionNeedsPassword.isNotEmpty()) {
                    add("${sourceDeletionNeedsPassword.size} source-deletion operation(s) need your password in History to verify the encrypted output. No file is deleted automatically during startup.")
                }
                if (attention > 0) {
                    add("An interrupted operation needs review. No visible or unverified file was deleted.")
                } else if (recovered > 0) {
                    add("$recovered interrupted output(s) were safely cleaned. You can retry the operation.")
                }
            }
            messages.takeIf { it.isNotEmpty() }?.joinToString(" ")?.let {
                it to (attention == 0 && !tempCleanup.hasFailures)
            }
        }.onSuccess { recoveryNotice = it }
            .onFailure {
                if (it is CancellationException) throw it
                recoveryNotice = "Startup cleanup or recovery could not be completed. Existing files were left untouched." to false
            }
    }

    fun retainReadPermission(uri: Uri?): SelectedDocument? {
        if (uri == null) return null
        val resolver = context.contentResolver
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // Some providers grant read access but refuse write access; keep these grants separate.
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val grants = runCatching { resolver.persistedUriPermissions.toList() }.getOrDefault(emptyList())
        val readUris = grants.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        val writeUris = grants.filter { it.isWritePermission }.map { it.uri.toString() }.toSet()
        return SelectedDocument(
            uri = uri,
            persistedReadPermission = PersistedUriGrantPolicy.isReadGrantPersisted(uri.toString(), readUris),
            persistedWritePermission = PersistedUriGrantPolicy.isWriteGrantPersisted(uri.toString(), writeUris)
        )
    }

    val encryptPicker = rememberLauncherForActivityResult(
        contract = OpenMultipleDocumentsWithWriteAccess()
    ) { uris ->
        selectedForEncryption = uris.mapNotNull(::retainReadPermission)
        if (selectedForEncryption.isNotEmpty()) {
            operationError = null
            completedResult = null
            password = ""
            confirmPassword = ""
            showEncryptionDialog = true
        }
    }


    val decryptPicker = rememberLauncherForActivityResult(
        contract = OpenMultipleDocumentsWithWriteAccess()
    ) { uris ->
        selectedForDecryption = uris.mapNotNull(::retainReadPermission)
        if (selectedForDecryption.isNotEmpty()) {
            operationError = null
            completedResult = null
            decryptedResult = null
            decryptPassword = ""
            showDecryptionDialog = true
        }
    }

    val permissionPicker = rememberLauncherForActivityResult(
        contract = OpenDocumentWithWriteAccess()
    ) { uri ->
        val itemId = permissionItemId
        permissionItemId = null
        if (uri != null && itemId != null) {
            scope.launch {
                val queuedItem = batchQueueDao.getItem(itemId)
                when {
                    queuedItem == null -> operationError = "The saved queue item no longer exists."
                    uri.toString() != queuedItem.sourceUri ->
                        operationError = "Select the exact same original document. A different file cannot replace a saved queue source."
                    else -> {
                        // Do not retain a grant for an unrelated file selected by mistake.
                        val selected = retainReadPermission(uri)
                        when {
                            selected?.persistedReadPermission != true ->
                                operationError = "Android did not grant persistent read access. The queue item remains unchanged."
                            batchQueueDao.restoreReadGrantForExactSource(
                                itemId = itemId,
                                selectedSourceUri = uri.toString(),
                                persistedWritePermission = selected.persistedWritePermission,
                                now = System.currentTimeMillis()
                            ) -> {
                                operationError = null
                                recoveryNotice = "Read access was restored for ${queuedItem.displayName}. The saved file queue is ready for password re-entry when all items are eligible." to true
                            }
                            else -> operationError = "The queue item changed before access could be restored. No source was replaced."
                        }
                    }
                }
            }
        }
    }

    fun sourceDisplayName(uri: Uri, index: Int): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && column >= 0) cursor.getString(column) else null
            }
        }.getOrNull()
        return name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "File ${index + 1}"
    }

    fun hasPersistedReadGrant(uri: Uri): Boolean {
        val grants = runCatching {
            context.contentResolver.persistedUriPermissions.asSequence()
                .filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        }.getOrDefault(emptySet())
        return PersistedUriGrantPolicy.isReadGrantPersisted(uri.toString(), grants)
    }

    fun hasPersistedWriteGrant(uri: Uri): Boolean {
        val grants = runCatching {
            context.contentResolver.persistedUriPermissions.asSequence()
                .filter { it.isWritePermission }.map { it.uri.toString() }.toSet()
        }.getOrDefault(emptySet())
        return PersistedUriGrantPolicy.isWriteGrantPersisted(uri.toString(), grants)
    }

    suspend fun createBatch(selected: List<SelectedDocument>, type: BatchQueueType): List<BatchQueueItemEntity> {
        val now = System.currentTimeMillis()
        val batchId = UUID.randomUUID().toString()
        val items = selected.mapIndexed { index, document ->
            val persisted = hasPersistedReadGrant(document.uri)
            val persistedWrite = hasPersistedWriteGrant(document.uri)
            BatchQueueItemEntity(
                id = UUID.randomUUID().toString(),
                batchId = batchId,
                position = index,
                sourceUri = document.uri.toString(),
                displayName = sourceDisplayName(document.uri, index),
                persistedReadPermission = persisted,
                persistedWritePermission = persistedWrite,
                status = if (persisted) BatchQueueItemStatus.QUEUED else BatchQueueItemStatus.NEEDS_PERMISSION,
                operationId = UUID.randomUUID().toString(),
                operationItemId = UUID.randomUUID().toString(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                errorCode = if (persisted) null else "PERSISTED_READ_PERMISSION_MISSING"
            )
        }
        batchQueueDao.insertBatchWithItems(
            BatchQueueEntity(batchId, type, BatchQueueStatus.READY, now, now), items
        )
        check(batchQueueDao.compareAndSetBatchStatus(
            batchId, BatchQueueStatus.READY, BatchQueueStatus.RUNNING, System.currentTimeMillis()
        ) == 1) { "The saved batch could not be started." }
        return items
    }

    suspend fun finishBatch(batchId: String, hasErrors: Boolean) {
        val itemStatuses = batchQueueDao.getItems(batchId).map { it.status }
        val finalStatus = when {
            itemStatuses.any {
                it == BatchQueueItemStatus.QUEUED ||
                    it == BatchQueueItemStatus.PROCESSING
            } -> BatchQueueStatus.PAUSED_NEEDS_PASSWORD
            itemStatuses.any {
                it == BatchQueueItemStatus.NEEDS_PERMISSION ||
                    it == BatchQueueItemStatus.NEEDS_REVIEW
            } -> BatchQueueStatus.NEEDS_ATTENTION
            itemStatuses.any { it == BatchQueueItemStatus.FAILED } || hasErrors ->
                BatchQueueStatus.COMPLETED_WITH_ERRORS
            itemStatuses.isNotEmpty() && itemStatuses.all {
                it == BatchQueueItemStatus.COMPLETED
            } -> BatchQueueStatus.COMPLETED
            else -> BatchQueueStatus.NEEDS_ATTENTION
        }
        batchQueueDao.compareAndSetBatchStatus(
            batchId, BatchQueueStatus.RUNNING, finalStatus, System.currentTimeMillis()
        )
    }

    suspend fun runResumedBatch(batchId: String, expectedType: BatchQueueType, passwordBytes: ByteArray) {
        try {
            val saved = batchQueueDao.getBatchWithItems(batchId) ?: error("The saved batch no longer exists.")
            check(saved.batch.type == expectedType) { "The saved batch type does not match." }
            check(saved.batch.status == BatchQueueStatus.PAUSED_NEEDS_PASSWORD) { "This batch is not in a resumable state." }
            check(BatchQueueResumePolicy.canResume(saved.batch.status, saved.items)) {
                "This batch contains files that need access or manual review. It cannot be resumed automatically."
            }
            val pending = saved.items.filter { it.status == BatchQueueItemStatus.QUEUED }
            val inaccessible = pending.filter { !hasPersistedReadGrant(Uri.parse(it.sourceUri)) }
            inaccessible.forEach { item ->
                batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.QUEUED, BatchQueueItemStatus.NEEDS_PERMISSION,
                    System.currentTimeMillis(), "PERSISTED_READ_PERMISSION_MISSING")
            }
            if (inaccessible.isNotEmpty()) {
                batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, BatchQueueStatus.NEEDS_ATTENTION, System.currentTimeMillis())
                operationError = "Some saved files no longer have read access. Grant access again before continuing."
                return
            }
            check(batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, BatchQueueStatus.RUNNING, System.currentTimeMillis()) == 1) {
                "The saved batch was claimed by another operation."
            }
            val failures = mutableListOf<String>()
            var succeeded = saved.items.count { it.status == BatchQueueItemStatus.COMPLETED }
            pending.forEachIndexed { index, item ->
                batchProgress = (saved.items.size - pending.size + index + 1) to saved.items.size
                if (batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.QUEUED, BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                    failures += item.displayName + ": queue state changed unexpectedly."
                    return@forEachIndexed
                }
                val itemPassword = passwordBytes.copyOf()
                try {
                    val uri = Uri.parse(item.sourceUri)
                    if (expectedType == BatchQueueType.LOCK) {
                        completedResult = coordinator.encryptSelectedDocument(sourceUri = uri, passwordUtf8 = itemPassword, operationIdOverride = item.operationId, operationItemIdOverride = item.operationItemId)
                    } else {
                        decryptedResult = coordinator.decryptSelectedDocument(sourceUri = uri, passwordUtf8 = itemPassword, operationIdOverride = item.operationId, operationItemIdOverride = item.operationItemId)
                    }
                    check(batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.PROCESSING, BatchQueueItemStatus.COMPLETED, System.currentTimeMillis()) == 1)
                    succeeded++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val journalStatus = operationDao.getOperation(item.operationId!!)?.status
                    val target = if (journalStatus == OperationStatus.RECOVERY_REQUIRED) BatchQueueItemStatus.NEEDS_REVIEW else BatchQueueItemStatus.FAILED
                    batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.PROCESSING, target, System.currentTimeMillis(), failure.javaClass.simpleName)
                    failures += item.displayName + ": " + (failure.message ?: "Operation failed")
                } finally { itemPassword.fill(0) }
            }
            batchFailures = failures
            batchStatus = "Saved batch finished: " + succeeded + " of " + saved.items.size + " files completed."
            if (failures.isNotEmpty()) operationError = failures.size.toString() + " file(s) could not be processed."
            finishBatch(batchId, failures.isNotEmpty())
        } catch (cancelled: CancellationException) {
            batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.RUNNING, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis())
            throw cancelled
        } catch (failure: Exception) {
            operationError = failure.message ?: "The saved batch could not be resumed safely."
            batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.RUNNING, BatchQueueStatus.NEEDS_ATTENTION, System.currentTimeMillis())
        } finally {
            passwordBytes.fill(0)
            isEncrypting = false
            isDecrypting = false
            resumeBatchId = null
        }
    }
    fun startEncryption() {
        val pendingResume = resumeBatchId
        if (pendingResume != null) {
            val assessment = Vlt1PasswordPolicy.assess(password)
            if (!assessment.isValid || password != confirmPassword || isEncrypting || isDecrypting) return
            val bytes = password.toByteArray(Charsets.UTF_8)
            password = ""; confirmPassword = ""; showEncryptionDialog = false
            isEncrypting = true; operationError = null
            scope.launch { runResumedBatch(pendingResume, BatchQueueType.LOCK, bytes) }
            return
        }
        val selected = selectedForEncryption.toList().takeIf { it.isNotEmpty() } ?: return
        val assessment = Vlt1PasswordPolicy.assess(password)
        if (!assessment.isValid || password != confirmPassword || isEncrypting) return

        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        password = ""
        confirmPassword = ""
        showEncryptionDialog = false
        operationError = null
        completedResult = null
        batchStatus = null
        batchProgress = 0 to selected.size
        batchFailures = emptyList()
        isEncrypting = true

        scope.launch {
            val failures = mutableListOf<String>()
            var succeeded = 0
            var durableBatchId: String? = null
            try {
                val queueItems = createBatch(selected, BatchQueueType.LOCK)
                durableBatchId = queueItems.first().batchId
                queueItems.forEachIndexed { index, queueItem ->
                    val document = selected[index]
                    batchProgress = (index + 1) to selected.size
                    if (!hasPersistedReadGrant(document.uri)) {
                        batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                            BatchQueueItemStatus.NEEDS_PERMISSION, System.currentTimeMillis(),
                            "PERSISTED_READ_PERMISSION_MISSING")
                        failures += queueItem.displayName + ": persistent read permission is unavailable."
                        return@forEachIndexed
                    }
                    if (batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                        BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                        failures += queueItem.displayName + ": queue state changed unexpectedly."
                        return@forEachIndexed
                    }
                    val itemPassword = passwordBytes.copyOf()
                    try {
                        completedResult = coordinator.encryptSelectedDocument(
                            sourceUri = document.uri, passwordUtf8 = itemPassword,
                            operationIdOverride = queueItem.operationId,
                            operationItemIdOverride = queueItem.operationItemId
                        )
                        check(batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.PROCESSING,
                            BatchQueueItemStatus.COMPLETED, System.currentTimeMillis()) == 1)
                        succeeded++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        val journalStatus = operationDao.getOperation(queueItem.operationId!!)?.status
                        val target = if (journalStatus == OperationStatus.RECOVERY_REQUIRED)
                            BatchQueueItemStatus.NEEDS_REVIEW else BatchQueueItemStatus.FAILED
                        batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.PROCESSING,
                            target, System.currentTimeMillis(), failure.javaClass.simpleName)
                        failures += queueItem.displayName + ": " + (failure.message ?: "Encryption failed")
                    } finally { itemPassword.fill(0) }
                }
                batchFailures = failures
                batchStatus = "Encryption finished: " + succeeded + " of " + selected.size + " files completed."
                if (failures.isNotEmpty()) operationError = failures.size.toString() + " file(s) could not be encrypted. Other files continued independently."
                durableBatchId?.let { finishBatch(it, failures.isNotEmpty()) }
            } catch (cancelled: CancellationException) {
                durableBatchId?.let { batchQueueDao.compareAndSetBatchStatus(it, BatchQueueStatus.RUNNING,
                    BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis()) }
                throw cancelled
            } catch (failure: Exception) {
                operationError = failure.message ?: "The durable encryption queue could not be created."
                durableBatchId?.let { finishBatch(it, true) }
            } finally {
                passwordBytes.fill(0)
                isEncrypting = false
            }
        }
    }


    fun startDecryption() {
        val pendingResume = resumeBatchId
        if (pendingResume != null) {
            val assessment = Vlt1PasswordPolicy.assess(decryptPassword)
            if (!assessment.isValid || isDecrypting || isEncrypting) return
            val bytes = decryptPassword.toByteArray(Charsets.UTF_8)
            decryptPassword = ""; showDecryptionDialog = false
            isDecrypting = true; operationError = null
            scope.launch { runResumedBatch(pendingResume, BatchQueueType.UNLOCK, bytes) }
            return
        }
        val selected = selectedForDecryption.toList().takeIf { it.isNotEmpty() } ?: return
        val assessment = Vlt1PasswordPolicy.assess(decryptPassword)
        if (!assessment.isValid || isDecrypting || isEncrypting) return

        val passwordBytes = decryptPassword.toByteArray(Charsets.UTF_8)
        decryptPassword = ""
        showDecryptionDialog = false
        operationError = null
        completedResult = null
        decryptedResult = null
        batchStatus = null
        batchProgress = 0 to selected.size
        batchFailures = emptyList()
        isDecrypting = true

        scope.launch {
            val failures = mutableListOf<String>()
            var succeeded = 0
            var durableBatchId: String? = null
            try {
                val queueItems = createBatch(selected, BatchQueueType.UNLOCK)
                durableBatchId = queueItems.first().batchId
                queueItems.forEachIndexed { index, queueItem ->
                    val document = selected[index]
                    batchProgress = (index + 1) to selected.size
                    if (!hasPersistedReadGrant(document.uri)) {
                        batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                            BatchQueueItemStatus.NEEDS_PERMISSION, System.currentTimeMillis(),
                            "PERSISTED_READ_PERMISSION_MISSING")
                        failures += queueItem.displayName + ": persistent read permission is unavailable."
                        return@forEachIndexed
                    }
                    if (batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                        BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                        failures += queueItem.displayName + ": queue state changed unexpectedly."
                        return@forEachIndexed
                    }
                    val itemPassword = passwordBytes.copyOf()
                    try {
                        decryptedResult = coordinator.decryptSelectedDocument(
                            sourceUri = document.uri, passwordUtf8 = itemPassword,
                            operationIdOverride = queueItem.operationId,
                            operationItemIdOverride = queueItem.operationItemId
                        )
                        check(batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.PROCESSING,
                            BatchQueueItemStatus.COMPLETED, System.currentTimeMillis()) == 1)
                        succeeded++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        val journalStatus = operationDao.getOperation(queueItem.operationId!!)?.status
                        val target = if (journalStatus == OperationStatus.RECOVERY_REQUIRED)
                            BatchQueueItemStatus.NEEDS_REVIEW else BatchQueueItemStatus.FAILED
                        batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.PROCESSING,
                            target, System.currentTimeMillis(), failure.javaClass.simpleName)
                        failures += queueItem.displayName + ": " + (failure.message ?: "Decryption failed")
                    } finally { itemPassword.fill(0) }
                }
                batchFailures = failures
                batchStatus = "Decryption finished: " + succeeded + " of " + selected.size + " files completed."
                if (failures.isNotEmpty()) operationError = failures.size.toString() + " file(s) could not be restored. Other files continued independently."
                durableBatchId?.let { finishBatch(it, failures.isNotEmpty()) }
            } catch (cancelled: CancellationException) {
                durableBatchId?.let { batchQueueDao.compareAndSetBatchStatus(it, BatchQueueStatus.RUNNING,
                    BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis()) }
                throw cancelled
            } catch (failure: Exception) {
                operationError = failure.message ?: "The durable decryption queue could not be created."
                durableBatchId?.let { finishBatch(it, true) }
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
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .verticalScroll(homeScrollState)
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
                title = "Encrypt files",
                description = "Select one or more documents, photos or archives to create protected .vltx copies.",
                action = "CHOOSE FILES",
                selected = selectedForEncryption.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) it.first().uri.lastPathSegment else it.size.toString() + " files selected" },
                permissionRetained = selectedForEncryption.takeIf { it.isNotEmpty() }?.all { it.persistedReadPermission },
                enabled = !isEncrypting && !isDecrypting,
                onClick = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        operationError = "Secure output publishing currently requires Android 10 or later."
                    } else {                        encryptPicker.launch(arrayOf("*/*"))
                    }
                }
            )

            ActionCard(
                title = "Decrypt files",
                description = "Select one or more .vltx containers and restore their original contents.",
                action = "SELECT .VLTX FILES",
                selected = selectedForDecryption.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) it.first().uri.lastPathSegment else it.size.toString() + " files selected" },
                permissionRetained = selectedForDecryption.takeIf { it.isNotEmpty() }?.all { it.persistedReadPermission },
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
                            Text(if (isEncrypting) "  Encrypting file " + (batchProgress?.first ?: 0) + " of " + (batchProgress?.second ?: 0) + "…" else "  Decrypting file " + (batchProgress?.first ?: 0) + " of " + (batchProgress?.second ?: 0) + "…", color = VaultSilver, fontSize = 13.sp)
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

            batchStatus?.let { message ->
                StatusCard(title = "Batch completed", message = message, success = batchFailures.isEmpty())
            }
            batchFailures.takeIf { it.isNotEmpty() }?.let { failures ->
                StatusCard(title = "Files needing attention", message = failures.joinToString("\n"), success = false)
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
            if (sourceDeletionRecoveryPending) {
                OutlinedButton(
                    onClick = {
                        historyFilter = "ATTENTION"
                        scope.launch { homeScrollState.animateScrollTo(homeScrollState.maxValue) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("OPEN RECOVERY HISTORY")
                }
            }

            if (openBatches.isNotEmpty()) {
                Surface(modifier = Modifier.fillMaxWidth(), color = VaultPanel, shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Saved batch queue", color = VaultSilver, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        openBatches.forEach { entry ->
                            val completedCount = entry.items.count { it.status == BatchQueueItemStatus.COMPLETED }
                            val kind = if (entry.batch.type == BatchQueueType.LOCK) "Encryption" else "Decryption"
                            val state = when (entry.batch.status) {
                                BatchQueueStatus.READY -> "Ready"
                                BatchQueueStatus.RUNNING -> "Running"
                                BatchQueueStatus.PAUSED_NEEDS_PASSWORD -> "Paused — password required"
                                BatchQueueStatus.NEEDS_ATTENTION -> "Needs attention"
                                BatchQueueStatus.COMPLETED_WITH_ERRORS -> "Completed with errors"
                                BatchQueueStatus.COMPLETED -> "Completed"
                                BatchQueueStatus.CANCELLED -> "Cancelled"
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("$kind · $state · $completedCount/${entry.items.size} completed", color = VaultBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                entry.items.forEach { item ->
                                    val itemState = when (item.status) {
                                        BatchQueueItemStatus.QUEUED -> "Queued"
                                        BatchQueueItemStatus.PROCESSING -> "Interrupted — review required"
                                        BatchQueueItemStatus.COMPLETED -> "Completed"
                                        BatchQueueItemStatus.FAILED -> "Failed"
                                        BatchQueueItemStatus.NEEDS_PERMISSION -> "Access required"
                                        BatchQueueItemStatus.NEEDS_REVIEW -> "Review required"
                                    }
                                    Text("• ${item.displayName} — $itemState", color = if (item.status == BatchQueueItemStatus.NEEDS_REVIEW || item.status == BatchQueueItemStatus.NEEDS_PERMISSION || item.status == BatchQueueItemStatus.FAILED) VaultSilver else VaultMuted, fontSize = 11.sp)
                                    if (item.status == BatchQueueItemStatus.NEEDS_REVIEW) {
                                        Text(
                                            "This item is not retried automatically because its operation journal shows progress that needs manual review. Inspect the recorded operation before deciding what to do next.",
                                            color = VaultMuted,
                                            fontSize = 10.sp,
                                            lineHeight = 14.sp
                                        )
                                        val relatedOperation = item.operationId?.let { operationId ->
                                            recentOperations.firstOrNull { it.operation.id == operationId }
                                        }
                                        if (relatedOperation != null) {
                                            OutlinedButton(
                                                onClick = {
                                                    operationDetailsLoadError = null
                                                    selectedHistoryEntry = relatedOperation
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("OPEN OPERATION DETAILS")
                                            }
                                        } else {
                                            val operationId = item.operationId
                                            if (operationId != null) {
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            operationDetailsLoadingId = operationId
                                                            operationDetailsLoadError = null
                                                            try {
                                                                val historicalOperation = operationDao.getOperationWithItems(operationId)
                                                                if (historicalOperation != null) {
                                                                    selectedHistoryEntry = historicalOperation
                                                                } else {
                                                                    operationDetailsLoadError = "The recorded operation could not be found."
                                                                }
                                                            } catch (_: Exception) {
                                                                operationDetailsLoadError = "Could not load operation details. Please try again."
                                                            } finally {
                                                                operationDetailsLoadingId = null
                                                            }
                                                        }
                                                    },
                                                    enabled = operationDetailsLoadingId != operationId,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        if (operationDetailsLoadingId == operationId) {
                                                            "LOADING OPERATION..."
                                                        } else {
                                                            "LOAD OPERATION DETAILS"
                                                        }
                                                    )
                                                }
                                                operationDetailsLoadError?.let { message ->
                                                    Text(
                                                        message,
                                                        color = VaultMuted,
                                                        fontSize = 9.sp,
                                                        lineHeight = 13.sp
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    "Operation ID is unavailable, so its details cannot be loaded.",
                                                    color = VaultMuted,
                                                    fontSize = 9.sp,
                                                    lineHeight = 13.sp
                                                )
                                            }
                                            Text(
                                                buildString {
                                                    append("Operation ID: ")
                                                    append(operationId ?: "unavailable")
                                                    item.errorCode?.let { append(" · Error: ").append(it) }
                                                },
                                                color = VaultMuted,
                                                fontSize = 9.sp,
                                                lineHeight = 13.sp
                                            )
                                        }
                                    }
                                    if (item.status == BatchQueueItemStatus.NEEDS_PERMISSION) {
                                        OutlinedButton(
                                            onClick = {
                                                permissionItemId = item.id
                                                permissionPicker.launch(arrayOf("*/*"))
                                            },
                                            enabled = !isEncrypting && !isDecrypting,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("RESELECT THE SAME FILE")
                                        }
                                    }
                                }
                                val canResume = BatchQueueResumePolicy.canResume(entry.batch.status, entry.items)
                                if (canResume) {
                                    Button(onClick = {
                                        resumeBatchId = entry.batch.id
                                        operationError = null
                                        if (entry.batch.type == BatchQueueType.LOCK) {
                                            password = ""; confirmPassword = ""; showEncryptionDialog = true
                                        } else {
                                            decryptPassword = ""; showDecryptionDialog = true
                                        }
                                    }, enabled = !isEncrypting && !isDecrypting, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (entry.batch.type == BatchQueueType.LOCK) "RESUME ENCRYPTION" else "RESUME DECRYPTION")
                                    }
                                }
                            }
                        }
                    }
                }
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
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    launchOutputShare(
                                        context = context,
                                        outputUri = result.outputUri,
                                        displayName = result.outputDisplayName,
                                        mimeType = "application/octet-stream"
                                    )
                                }.onFailure {
                                    operationError = "The encrypted file was saved, but sharing could not be started."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("SHARE ENCRYPTED FILE")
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
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    launchOutputShare(
                                        context = context,
                                        outputUri = result.outputUri,
                                        displayName = result.outputDisplayName,
                                        mimeType = context.contentResolver.getType(Uri.parse(result.outputUri))
                                            ?: "application/octet-stream"
                                    )
                                }.onFailure {
                                    operationError = "The restored file was saved, but sharing could not be started."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("SHARE RESTORED FILE")
                        }
                    }
                }
            }

            OperationHistorySection(
                operations = filteredOperations,
                totalOperations = recentOperations.size,
                historyQuery = historyQuery,
                onHistoryQueryChange = { historyQuery = it },
                historyFilter = historyFilter,
                onHistoryFilterChange = { historyFilter = it },
                onSelectOperation = { selectedHistoryEntry = it }
            )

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


    selectedHistoryEntry?.let { entry ->
        OperationDetailsDialog(
            entry = entry,
            onDismiss = { selectedHistoryEntry = null },
            onRecoverSourceDeletion = { operationId, enteredPassword ->
                val passwordBytes = enteredPassword.toByteArray(Charsets.UTF_8)
                try {
                    coordinator.recoverInterruptedSourceDeletion(operationId, passwordBytes).also {
                        selectedHistoryEntry = operationDao.getOperationWithItems(operationId)
                            ?: selectedHistoryEntry
                        sourceDeletionRecoveryPending =
                            coordinator.getInterruptedSourceDeletionOperations().isNotEmpty()
                    }
                } finally {
                    passwordBytes.fill(0)
                }
            }
        )
    }

    if (showDecryptionDialog) {
        DecryptionPasswordDialog(
            fileName = if (resumeBatchId != null) "Saved decryption batch" else selectedForDecryption.let { if (it.size == 1) it.first().uri.lastPathSegment ?: "Encrypted file" else it.size.toString() + " encrypted files" },
            password = decryptPassword,
            onPasswordChange = { decryptPassword = it },
            onDismiss = {
                decryptPassword = ""
                showDecryptionDialog = false
                resumeBatchId = null
            },
            onDecrypt = ::startDecryption
        )
    }

    if (showEncryptionDialog) {
        EncryptionPasswordDialog(
            fileName = if (resumeBatchId != null) "Saved encryption batch" else selectedForEncryption.let { if (it.size == 1) it.first().uri.lastPathSegment ?: "Selected file" else it.size.toString() + " files" },
            password = password,
            confirmPassword = confirmPassword,
            onPasswordChange = { password = it },
            onConfirmPasswordChange = { confirmPassword = it },
            onDismiss = {
                password = ""
                confirmPassword = ""
                showEncryptionDialog = false
                resumeBatchId = null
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
        modifier = Modifier.imePadding(),
        onDismissRequest = onDismiss,
        title = { Text("Protect this file") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
        modifier = Modifier.imePadding(),
        onDismissRequest = onDismiss,
        title = { Text("Unlock this file") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        "Access may need to be granted again after leaving the app"                    },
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
private fun OperationHistorySection(
    operations: List<VaultOperationWithItems>,
    totalOperations: Int,
    historyQuery: String,
    onHistoryQueryChange: (String) -> Unit,
    historyFilter: String,
    onHistoryFilterChange: (String) -> Unit,
    onSelectOperation: (VaultOperationWithItems) -> Unit
) {
    val completedCount = operations.count { it.operation.status == OperationStatus.COMPLETED }
    val attentionCount = operations.count { it.operation.status != OperationStatus.COMPLETED }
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
                Text("$totalOperations shown", color = VaultMuted, fontSize = 10.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Completed: $completedCount", color = VaultBlue, fontSize = 10.sp)
                Text("Needs attention: $attentionCount", color = if (attentionCount > 0) Color(0xFFFFB4AB) else VaultMuted, fontSize = 10.sp)
            }
            OutlinedTextField(
                value = historyQuery,
                onValueChange = onHistoryQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search files, operation ID or error") }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("ALL" to "All", "ENCRYPT" to "Encrypt", "DECRYPT" to "Decrypt", "ATTENTION" to "Attention")
                    .forEach { (key, label) ->
                        TextButton(onClick = { onHistoryFilterChange(key) }) {
                            Text(
                                label,
                                color = if (historyFilter == key) VaultBlue else VaultMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
            }
            if (operations.isEmpty()) {
                Text(
                    if (historyQuery.isNotBlank() || historyFilter != "ALL") {
                        "No operations match this search or filter."
                    } else {
                        "Your file operations will appear here."
                    },
                    color = VaultMuted,
                    fontSize = 12.sp
                )
            } else {
                operations.forEach { entry ->
                    OperationHistoryItem(entry, onClick = { onSelectOperation(entry) })
                }
            }
        }
    }
}

@Composable
private fun OperationHistoryItem(entry: VaultOperationWithItems, onClick: () -> Unit) {
    val operation = entry.operation
    val isSuccess = operation.status == OperationStatus.COMPLETED
    val needsAttention = operation.status == OperationStatus.RECOVERY_REQUIRED ||
        operation.status == OperationStatus.ENCRYPTION_FAILED_RETRYABLE ||
        operation.status == OperationStatus.DECRYPTION_FAILED_RETRYABLE ||
        operation.status == OperationStatus.SOURCE_DELETE_REQUESTED ||
        operation.status == OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE ||
        operation.status == OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE
    val statusColor = when {
        isSuccess -> VaultBlue
        needsAttention -> Color(0xFFFF8A80)
        else -> VaultMuted
    }
    val action = if (operation.type == OperationType.LOCK) "ENCRYPTED" else "DECRYPTED"
    val date = remember(operation.createdAtEpochMs) {
        formatJalaliDate(operation.createdAtEpochMs, "yyyy/MM/dd  HH:mm")
    }

    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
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
                operationStatusLabel(operation.status),
                color = statusColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
        entry.items.forEach { item ->
            Text(item.originalDisplayName, color = VaultSilver, fontSize = 11.sp, maxLines = 1)
        }
        Text(date, color = VaultMuted, fontSize = 9.sp)
        Text("Tap to view operation details", color = VaultBlue.copy(alpha = 0.75f), fontSize = 9.sp)
    }
}

@Composable
private fun OperationDetailsDialog(
    entry: VaultOperationWithItems,
    onDismiss: () -> Unit,
    onRecoverSourceDeletion: suspend (String, String) -> ir.behnamghafari.vaultix.operations.InterruptedSourceDeletionOutcome
) {
    val recoveryScope = rememberCoroutineScope()
    val operation = entry.operation
    var recoveryPassword by remember(operation.id) { mutableStateOf("") }
    var recoveryMessage by remember(operation.id) { mutableStateOf<String?>(null) }
    var recoveryInProgress by remember(operation.id) { mutableStateOf(false) }
    val canRecoverSourceDeletion = operation.type == OperationType.LOCK &&
        operation.status in setOf(
            OperationStatus.SOURCE_DELETE_REQUESTED,
            OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE
        )
    val recoveryPasswordAssessment = Vlt1PasswordPolicy.assess(recoveryPassword)
    val created = remember(operation.createdAtEpochMs) {
        formatJalaliDate(operation.createdAtEpochMs, "yyyy/MM/dd HH:mm:ss")
    }
    val updated = remember(operation.updatedAtEpochMs) {
        formatJalaliDate(operation.updatedAtEpochMs, "yyyy/MM/dd HH:mm:ss")
    }
    val duration = remember(operation.createdAtEpochMs, operation.updatedAtEpochMs) {
        formatOperationDuration(operation.createdAtEpochMs, operation.updatedAtEpochMs)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (operation.type == OperationType.LOCK) "Encryption details" else "Decryption details", color = VaultSilver) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailLine("Status", operationStatusLabel(operation.status))
                DetailLine("Created", created)
                DetailLine("Last updated", updated)
                DetailLine("Elapsed time", duration)
                DetailLine("Operation ID", operation.id)
                operation.errorCode?.let { code ->
                    DetailLine("Error code", code)
                    Text(errorCodeDescription(code), color = Color(0xFFFFB4AB), fontSize = 11.sp, lineHeight = 16.sp)
                }
                if (canRecoverSourceDeletion) {
                    Text(
                        "No file is deleted automatically. After you enter the original password and tap VERIFY & RESUME, Vaultix authenticates the saved encrypted output again before attempting deletion of the exact original file. Encryption will not be repeated.",
                        color = VaultMuted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    OutlinedTextField(
                        value = recoveryPassword,
                        onValueChange = { recoveryPassword = it; recoveryMessage = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Original encryption password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    recoveryMessage?.let {
                        Text(it, color = Color(0xFFFFB4AB), fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
                entry.items.forEachIndexed { index, item ->
                    if (entry.items.size > 1) Text("File ${index + 1}", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    DetailLine("File name", item.originalDisplayName)
                    DetailLine("File status", item.status.name.replace('_', ' '))
                    DetailLine("Type", item.mimeType ?: "Unknown")
                    DetailLine("Size", item.expectedSizeBytes?.let(::formatFileSize) ?: "Unknown")
                    item.errorCode?.let { code ->
                        DetailLine("File error", code)
                        Text(errorCodeDescription(code), color = Color(0xFFFFB4AB), fontSize = 11.sp)
                    }
                }
                Text("For privacy, file-provider addresses and internal storage paths are not shown.", color = VaultMuted, fontSize = 10.sp, lineHeight = 14.sp)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRecoverSourceDeletion) {
                    Button(
                        enabled = recoveryPasswordAssessment.isValid && !recoveryInProgress,
                        onClick = {
                            recoveryScope.launch {
                                recoveryInProgress = true
                                recoveryMessage = "Authenticating the saved encrypted output…"
                                val enteredPassword = recoveryPassword
                                recoveryPassword = ""
                                try {
                                    recoveryMessage = when (onRecoverSourceDeletion(operation.id, enteredPassword).state) {
                                        InterruptedSourceDeletionState.COMPLETED ->
                                            "Verified. The original source was deleted successfully."
                                        InterruptedSourceDeletionState.SOURCE_ALREADY_MISSING ->
                                            "Verified. The original source was already missing."
                                        InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE ->
                                            "The original source was retained. Check provider access and retry."
                                        InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED ->
                                            "Authentication failed. The original source was not deleted."
                                        InterruptedSourceDeletionState.JOURNAL_REJECTED,
                                        InterruptedSourceDeletionState.OPERATION_NOT_FOUND,
                                        InterruptedSourceDeletionState.UNSUPPORTED_OPERATION ->
                                            "Recovery was rejected. The original source was not deleted."
                                    }
                                } catch (cancelled: CancellationException) {
                                    recoveryMessage = "Recovery was interrupted. Reopen operation details and check its saved status before retrying."
                                    throw cancelled
                                } catch (_: Exception) {
                                    recoveryMessage = "Recovery failed. Reopen operation details and check its saved status before retrying."
                                } finally {
                                    recoveryInProgress = false
                                }
                            }
                        }
                    ) {
                        Text(if (recoveryInProgress) "VERIFYING…" else "VERIFY & RESUME")
                    }
                }
                TextButton(onClick = onDismiss) { Text("CLOSE") }
            }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = VaultMuted, fontSize = 10.sp)
        Text(value, color = VaultSilver, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

private fun formatJalaliDate(timestamp: Long, pattern: String): String {
    val persianLocale = android.icu.util.ULocale("fa_IR@calendar=persian")
    val formatter = android.icu.text.SimpleDateFormat(pattern, persianLocale)
    return formatter.format(java.util.Date(timestamp))
}

private fun formatOperationDuration(startedAt: Long, finishedAt: Long): String {
    val totalSeconds = ((finishedAt - startedAt).coerceAtLeast(0L)) / 1_000L
    return when {
        totalSeconds < 60L -> "$totalSeconds sec"
        totalSeconds < 3_600L -> "${totalSeconds / 60L} min ${totalSeconds % 60L} sec"
        else -> "${totalSeconds / 3_600L} hr ${(totalSeconds % 3_600L) / 60L} min"
    }
}

private fun operationStatusLabel(status: OperationStatus): String = when (status) {
    OperationStatus.COMPLETED -> "Completed"
    OperationStatus.RECOVERY_REQUIRED -> "Needs recovery"
    OperationStatus.ENCRYPTION_FAILED_RETRYABLE -> "Encryption can be retried"
    OperationStatus.DECRYPTION_FAILED_RETRYABLE -> "Decryption can be retried"
    OperationStatus.SOURCE_DELETE_REQUESTED -> "Original file deletion needs recovery"
    OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE -> "Source cleanup can be retried"
    OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE -> "Encrypted source cleanup can be retried"
    else -> status.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun errorCodeDescription(code: String): String = when (code) {
    "SOURCE_PERMISSION_DENIED" -> "Android no longer grants access to the selected source file. Select it again."
    "INVALID_INPUT" -> "The selected file or supplied input did not pass validation."
    "INSUFFICIENT_STORAGE" -> "Not enough free internal storage. Free up space and try again; your original file was not changed."
    "STORAGE_IO_FAILED" -> "Android storage reported a read or write failure. Check available space and permissions."
    "ENCRYPTION_OR_PUBLISH_FAILED" -> "Encryption or safe output publishing did not complete."
    "INTERRUPTED_PENDING_OUTPUT_CLEANED" -> "The app stopped during an operation. Its owned temporary output was cleaned safely."
    "RECOVERY_REQUIRED_OUTPUT_RECONCILED" -> "The pending output was reconciled. The operation can be retried."
    else -> "This operation stopped before completion. Your original source was not intentionally modified."
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return String.format(java.util.Locale.getDefault(), "%.2f %s", value, units[unit])
}

private data class BatchQueueRecoverySummary(
    val reviewItems: Int,
    val permissionItems: Int
)

/**
 * Reconciles durable batches once during startup. This routine never reads,
 * stores, or derives passwords or key material.
 */
private suspend fun reconcileDurableBatchQueues(
    context: Context,
    batchQueueDao: BatchQueueDao,
    operationDao: VaultOperationDao
): BatchQueueRecoverySummary {
    var reviewItems = 0
    var permissionItems = 0
    val batches = batchQueueDao.observeOpenBatches().first()

    fun hasPersistedReadGrant(uri: Uri): Boolean {
        val grants = runCatching {
            context.contentResolver.persistedUriPermissions.asSequence()
                .filter { it.isReadPermission }
                .map { it.uri.toString() }
                .toSet()
        }.getOrDefault(emptySet())
        return PersistedUriGrantPolicy.isReadGrantPersisted(uri.toString(), grants)
    }

    for (entry in batches) {
        val batch = entry.batch
        var batchStatus = batch.status
        if (batchStatus == BatchQueueStatus.RUNNING) {
            if (batchQueueDao.pauseRunningBatchAfterProcessDeath(batch.id, System.currentTimeMillis())) {
                batchStatus = BatchQueueStatus.PAUSED_NEEDS_PASSWORD
            } else {
                batchStatus = batchQueueDao.getBatch(batch.id)?.status ?: batchStatus
            }
        } else if (batchStatus == BatchQueueStatus.READY) {
            if (batchQueueDao.compareAndSetBatchStatus(
                    batch.id, BatchQueueStatus.READY,
                    BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis()
                ) == 1
            ) batchStatus = BatchQueueStatus.PAUSED_NEEDS_PASSWORD
        }

        for (queueItem in entry.items) {
            val current = batchQueueDao.getItem(queueItem.id) ?: continue
            val uri = runCatching { Uri.parse(current.sourceUri) }.getOrNull()
            val permissionAvailable = uri != null && hasPersistedReadGrant(uri)

            when (current.status) {
                BatchQueueItemStatus.COMPLETED,
                BatchQueueItemStatus.FAILED,
                BatchQueueItemStatus.NEEDS_REVIEW -> Unit

                BatchQueueItemStatus.QUEUED -> {
                    if (!permissionAvailable) {
                        batchQueueDao.compareAndSetItemStatus(
                            current.id, BatchQueueItemStatus.QUEUED,
                            BatchQueueItemStatus.NEEDS_PERMISSION, System.currentTimeMillis(),
                            "PERSISTED_READ_PERMISSION_MISSING"
                        )
                    }
                }

                BatchQueueItemStatus.NEEDS_PERMISSION -> {
                    if (permissionAvailable) {
                        batchQueueDao.compareAndSetItemStatus(
                            current.id, BatchQueueItemStatus.NEEDS_PERMISSION,
                            BatchQueueItemStatus.QUEUED, System.currentTimeMillis(),
                            errorCode = null
                        )
                    }
                }

                BatchQueueItemStatus.PROCESSING -> {
                    val operation = current.operationId?.let { operationDao.getOperation(it) }
                    val operationItem = current.operationItemId?.let { operationDao.getItem(it) }
                    val expectedType = when (batch.type) {
                        BatchQueueType.LOCK -> OperationType.LOCK
                        BatchQueueType.UNLOCK -> OperationType.UNLOCK
                    }
                    val target = BatchQueueRecoveryPolicy.decideInterruptedItem(
                        persistedReadPermission = permissionAvailable,
                        expectedOperationId = current.operationId,
                        expectedOperationItemId = current.operationItemId,
                        expectedOperationType = expectedType,
                        expectedSourceUri = current.sourceUri,
                        operation = operation,
                        operationItem = operationItem
                    )
                    val error = when (target) {
                        BatchQueueItemStatus.QUEUED -> "INTERRUPTED_BEFORE_OPERATION_START"
                        BatchQueueItemStatus.NEEDS_PERMISSION -> "PERSISTED_READ_PERMISSION_MISSING"
                        BatchQueueItemStatus.COMPLETED -> null
                        else -> "INTERRUPTED_OPERATION_REQUIRES_REVIEW"
                    }
                    batchQueueDao.compareAndSetItemStatus(
                        current.id, BatchQueueItemStatus.PROCESSING,
                        target, System.currentTimeMillis(), error
                    )
                }
            }
        }

        val reconciledItems = batchQueueDao.getItems(batch.id)
        reviewItems += reconciledItems.count { it.status == BatchQueueItemStatus.NEEDS_REVIEW }
        permissionItems += reconciledItems.count { it.status == BatchQueueItemStatus.NEEDS_PERMISSION }
        val finalStatus = when {
            reconciledItems.any {
                it.status == BatchQueueItemStatus.QUEUED ||
                    it.status == BatchQueueItemStatus.PROCESSING
            } -> BatchQueueStatus.PAUSED_NEEDS_PASSWORD
            reconciledItems.any {
                it.status == BatchQueueItemStatus.NEEDS_PERMISSION ||
                    it.status == BatchQueueItemStatus.NEEDS_REVIEW ||
                    it.status == BatchQueueItemStatus.FAILED
            } -> BatchQueueStatus.NEEDS_ATTENTION
            reconciledItems.isNotEmpty() && reconciledItems.all {
                it.status == BatchQueueItemStatus.COMPLETED
            } -> BatchQueueStatus.COMPLETED
            else -> BatchQueueStatus.NEEDS_ATTENTION
        }
        if (batchStatus != finalStatus) {
            batchQueueDao.compareAndSetBatchStatus(
                batch.id, batchStatus, finalStatus, System.currentTimeMillis()
            )
        }
    }

    return BatchQueueRecoverySummary(reviewItems, permissionItems)
}