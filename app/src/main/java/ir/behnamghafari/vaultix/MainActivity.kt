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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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

private enum class VaultixTab(val label: String, val symbol: String) {
    HOME("خانه", "⌂"),
    VAULT("گاوصندوق", "▣"),
    OPERATIONS("عملیات", "◷"),
    HISTORY("پیشینه", "≡")
}

private data class VaultFileEntry(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val createdAtEpochMs: Long
)

private fun privateVaultFile(context: Context, uri: Uri): java.io.File? {
    if (uri.scheme != "content" ||
        uri.authority != "${context.packageName}.files" ||
        uri.pathSegments.size != 2 ||
        uri.pathSegments[0] != "vault"
    ) return null
    val name = uri.lastPathSegment ?: return null
    if (name.isBlank() || name == "." || name == ".." ||
        !name.endsWith(".vltx", ignoreCase = true) ||
        name.any { it == '/' || it == '\\' || it.isISOControl() }
    ) return null
    return runCatching {
        val root = java.io.File(context.filesDir, "vaultix/vault").canonicalFile
        val file = java.io.File(root, name).canonicalFile
        if (file.parentFile != root || !file.isFile ||
            java.nio.file.Files.isSymbolicLink(file.toPath())
        ) null else file
    }.getOrNull()
}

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
    context.startActivity(Intent.createChooser(sendIntent, "اشتراک‌گذاری $displayName"))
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
    var selectedTab by remember { mutableStateOf(VaultixTab.HOME) }

    val recentOperations by remember(coordinator) {
        VaultixDatabase.getInstance(context).vaultOperationDao().observeRecentOperations()
    }.collectAsState(initial = emptyList())

    val completedLockOperations by remember(operationDao) {
        operationDao.observeCompletedLockOperations()
    }.collectAsState(initial = emptyList())

    val vaultFiles = remember(completedLockOperations, context) {
        completedLockOperations.flatMap { entry ->
            entry.items.mapNotNull { item ->
                if (item.status != OperationItemStatus.COMPLETED) return@mapNotNull null
                val uri = item.outputUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    ?: return@mapNotNull null
                val file = privateVaultFile(context, uri) ?: return@mapNotNull null
                VaultFileEntry(uri, file.name, file.length(), entry.operation.createdAtEpochMs)
            }
        }
    }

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
                    add("${tempCleanup.deletedFiles} فایل موقت قدیمی پاک‌سازی شد.")
                }
                if (tempCleanup.hasFailures) {
                    add("برخی فایل‌های موقت خصوصی بررسی یا پاک‌سازی نشدند.")
                }
                if (queueRecovery.reviewItems > 0 || queueRecovery.permissionItems > 0) {
                    add("${queueRecovery.reviewItems} فایل در صف نیازمند بررسی و ${queueRecovery.permissionItems} فایل نیازمند دسترسی دوباره است.")
                }
                if (sourceDeletionNeedsPassword.isNotEmpty()) {
                    add("${sourceDeletionNeedsPassword.size} عملیات حذف فایل اصلی به گذرواژه شما نیاز دارد. برای بررسی خروجی رمزگذاری‌شده به بخش «پیشینه» بروید. هنگام شروع برنامه هیچ فایلی خودکار حذف نمی‌شود.")
                }
                if (attention > 0) {
                    add("یک عملیات نیمه‌تمام نیاز به بررسی دارد. هیچ فایل قابل‌مشاهده یا تأییدنشده‌ای حذف نشده است.")
                } else if (recovered > 0) {
                    add("$recovered خروجی نیمه‌تمام با ایمنی پاک‌سازی شد. می‌توانید عملیات را دوباره انجام دهید.")
                }
            }
            messages.takeIf { it.isNotEmpty() }?.joinToString(" ")?.let {
                it to (attention == 0 && !tempCleanup.hasFailures)
            }
        }.onSuccess { recoveryNotice = it }
            .onFailure {
                if (it is CancellationException) throw it
                recoveryNotice = "پاک‌سازی یا بازیابی هنگام شروع کامل نشد. فایل‌های موجود دست‌نخورده باقی ماندند." to false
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
                    queuedItem == null -> operationError = "مورد ذخیره‌شده در صف دیگر وجود ندارد."
                    uri.toString() != queuedItem.sourceUri ->
                        operationError = "همان فایل اصلی را دوباره انتخاب کنید. فایل دیگری نمی‌تواند جایگزین فایل ذخیره‌شده در صف شود."
                    else -> {
                        // Do not retain a grant for an unrelated file selected by mistake.
                        val selected = retainReadPermission(uri)
                        when {
                            selected?.persistedReadPermission != true ->
                                operationError = "اندروید دسترسی پایدار خواندن را نداد. مورد صف تغییری نکرد."
                            batchQueueDao.restoreReadGrantForExactSource(
                                itemId = itemId,
                                selectedSourceUri = uri.toString(),
                                persistedWritePermission = selected.persistedWritePermission,
                                now = System.currentTimeMillis()
                            ) -> {
                                operationError = null
                                recoveryNotice = "دسترسی خواندن برای «${queuedItem.displayName}» بازیابی شد. پس از آماده‌شدن همه فایل‌ها می‌توانید گذرواژه را دوباره وارد کنید." to true
                            }
                            else -> operationError = "مورد صف پیش از بازیابی دسترسی تغییر کرده است. هیچ فایل مبدأیی جایگزین نشد."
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
            ?: "فایل ${index + 1}"
    }

    fun hasPersistedReadGrant(uri: Uri): Boolean {
        if (privateVaultFile(context, uri) != null) return true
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
        ) == 1) { "شروع دسته ذخیره‌شده ممکن نشد." }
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
            val saved = batchQueueDao.getBatchWithItems(batchId) ?: error("دسته ذخیره‌شده دیگر وجود ندارد.")
            check(saved.batch.type == expectedType) { "نوع دسته ذخیره‌شده مطابقت ندارد." }
            check(saved.batch.status == BatchQueueStatus.PAUSED_NEEDS_PASSWORD) { "این دسته در وضعیت قابل ادامه نیست." }
            check(BatchQueueResumePolicy.canResume(saved.batch.status, saved.items)) {
                "این دسته فایل‌هایی دارد که به دسترسی دوباره یا بررسی دستی نیاز دارند؛ ادامه خودکار ممکن نیست."
            }
            val pending = saved.items.filter { it.status == BatchQueueItemStatus.QUEUED }
            val inaccessible = pending.filter { !hasPersistedReadGrant(Uri.parse(it.sourceUri)) }
            inaccessible.forEach { item ->
                batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.QUEUED, BatchQueueItemStatus.NEEDS_PERMISSION,
                    System.currentTimeMillis(), "PERSISTED_READ_PERMISSION_MISSING")
            }
            if (inaccessible.isNotEmpty()) {
                batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, BatchQueueStatus.NEEDS_ATTENTION, System.currentTimeMillis())
                operationError = "دسترسی خواندن برخی فایل‌ها از بین رفته است. پیش از ادامه، دوباره دسترسی بدهید."
                return
            }
            check(batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, BatchQueueStatus.RUNNING, System.currentTimeMillis()) == 1) {
                "این دسته توسط عملیات دیگری در حال اجراست."
            }
            val failures = mutableListOf<String>()
            var succeeded = saved.items.count { it.status == BatchQueueItemStatus.COMPLETED }
            pending.forEachIndexed { index, item ->
                batchProgress = (saved.items.size - pending.size + index + 1) to saved.items.size
                if (batchQueueDao.compareAndSetItemStatus(item.id, BatchQueueItemStatus.QUEUED, BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                    failures += item.displayName + ": وضعیت صف به‌طور غیرمنتظره تغییر کرد."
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
                    failures += item.displayName + ": " + ("عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید.")
                } finally { itemPassword.fill(0) }
            }
            batchFailures = failures
            batchStatus = "پایان دسته: " + succeeded + " از " + saved.items.size + " فایل با موفقیت انجام شد."
            if (failures.isNotEmpty()) operationError = failures.size.toString() + " فایل پردازش نشد."
            finishBatch(batchId, failures.isNotEmpty())
        } catch (cancelled: CancellationException) {
            batchQueueDao.compareAndSetBatchStatus(batchId, BatchQueueStatus.RUNNING, BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis())
            throw cancelled
        } catch (failure: Exception) {
            operationError = "عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید."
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
            selectedTab = VaultixTab.OPERATIONS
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
                        failures += queueItem.displayName + ": دسترسی پایدار خواندن در دسترس نیست."
                        return@forEachIndexed
                    }
                    if (batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                        BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                        failures += queueItem.displayName + ": وضعیت صف به‌طور غیرمنتظره تغییر کرد."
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
                        failures += queueItem.displayName + ": " + ("عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید.")
                    } finally { itemPassword.fill(0) }
                }
                batchFailures = failures
                batchStatus = "پایان رمزگذاری: " + succeeded + " از " + selected.size + " فایل با موفقیت انجام شد."
                if (failures.isNotEmpty()) operationError = failures.size.toString() + " فایل رمزگذاری نشد؛ پردازش سایر فایل‌ها ادامه یافت."
                durableBatchId?.let { finishBatch(it, failures.isNotEmpty()) }
            } catch (cancelled: CancellationException) {
                durableBatchId?.let { batchQueueDao.compareAndSetBatchStatus(it, BatchQueueStatus.RUNNING,
                    BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis()) }
                throw cancelled
            } catch (failure: Exception) {
                operationError = "عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید."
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
            selectedTab = VaultixTab.OPERATIONS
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
                        failures += queueItem.displayName + ": دسترسی پایدار خواندن در دسترس نیست."
                        return@forEachIndexed
                    }
                    if (batchQueueDao.compareAndSetItemStatus(queueItem.id, BatchQueueItemStatus.QUEUED,
                        BatchQueueItemStatus.PROCESSING, System.currentTimeMillis()) != 1) {
                        failures += queueItem.displayName + ": وضعیت صف به‌طور غیرمنتظره تغییر کرد."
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
                        failures += queueItem.displayName + ": " + ("عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید.")
                    } finally { itemPassword.fill(0) }
                }
                batchFailures = failures
                batchStatus = "پایان رمزگشایی: " + succeeded + " از " + selected.size + " فایل با موفقیت انجام شد."
                if (failures.isNotEmpty()) operationError = failures.size.toString() + " فایل بازیابی نشد؛ پردازش سایر فایل‌ها ادامه یافت."
                durableBatchId?.let { finishBatch(it, failures.isNotEmpty()) }
            } catch (cancelled: CancellationException) {
                durableBatchId?.let { batchQueueDao.compareAndSetBatchStatus(it, BatchQueueStatus.RUNNING,
                    BatchQueueStatus.PAUSED_NEEDS_PASSWORD, System.currentTimeMillis()) }
                throw cancelled
            } catch (failure: Exception) {
                operationError = "عملیات کامل نشد. فایل اصلی دست‌نخورده باقی مانده است؛ فضای خالی و دسترسی فایل را بررسی کنید."
                durableBatchId?.let { finishBatch(it, true) }
            } finally {
                passwordBytes.fill(0)
                isDecrypting = false
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    Surface(modifier = Modifier.fillMaxSize(), color = VaultNavy) {
        Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            modifier = Modifier
                .weight(1f)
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
                    Text("حریم خصوصی، بدون فضای ابری", color = VaultBlue, fontSize = 10.sp, letterSpacing = 0.4.sp)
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

            if (selectedTab == VaultixTab.HOME) {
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
                        Text("  محافظت آفلاین", color = VaultBlue, fontSize = 11.sp, letterSpacing = 1.sp)
                    }
                    Text("گاوصندوق خصوصی شما", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "فایل‌ها را پیش از اشتراک‌گذاری رمزگذاری کنید یا در همین دستگاه امن نگه دارید.",
                        color = VaultMuted,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Text(
                        "بدون حساب کاربری • بدون فضای ابری • فایل‌ها متعلق به شما هستند",
                        color = VaultSilver.copy(alpha = 0.78f),
                        fontSize = 11.sp
                    )
                }
            }

            Text("امنیت فایل‌ها", color = VaultMuted, fontSize = 11.sp, letterSpacing = 1.4.sp)

            ActionCard(
                title = "رمزگذاری فایل‌ها",
                description = "یک یا چند سند، عکس یا فایل فشرده را برای ساخت نسخه رمزگذاری‌شده انتخاب کنید.",
                action = "انتخاب فایل‌ها",
                selected = selectedForEncryption.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) it.first().uri.lastPathSegment else it.size.toString() + " فایل انتخاب شده" },
                permissionRetained = selectedForEncryption.takeIf { it.isNotEmpty() }?.all { it.persistedReadPermission },
                enabled = !isEncrypting && !isDecrypting,
                onClick = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        operationError = "ذخیره امن خروجی به اندروید ۱۰ یا بالاتر نیاز دارد."
                    } else {                        encryptPicker.launch(arrayOf("*/*"))
                    }
                }
            )

            ActionCard(
                title = "رمزگشایی فایل‌ها",
                description = "یک یا چند فایل ‎.vltx را انتخاب کنید تا محتوای اصلی آن‌ها بازیابی شود.",
                action = "انتخاب فایل‌های ‎.vltx",
                selected = selectedForDecryption.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) it.first().uri.lastPathSegment else it.size.toString() + " فایل انتخاب شده" },
                permissionRetained = selectedForDecryption.takeIf { it.isNotEmpty() }?.all { it.persistedReadPermission },
                enabled = !isEncrypting && !isDecrypting,
                onClick = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        operationError = "ذخیره امن خروجی به اندروید ۱۰ یا بالاتر نیاز دارد."
                    } else {
                        decryptPicker.launch(arrayOf("*/*"))
                    }
                }
            )

            }

            if (selectedTab == VaultixTab.VAULT) {
                Text("گاوصندوق فایل‌ها", color = VaultSilver, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "فایل‌های رمزگذاری‌شده در فضای خصوصی برنامه نگهداری می‌شوند و در فایل‌منیجر نمایش داده نمی‌شوند.",
                    color = VaultMuted, fontSize = 13.sp, lineHeight = 20.sp
                )
                if (vaultFiles.isEmpty()) {
                    Surface(Modifier.fillMaxWidth(), color = VaultPanel, shape = RoundedCornerShape(18.dp)) {
                        Text(
                            "هنوز فایلی در گاوصندوق ندارید. پس از رمزگذاری، فایل‌ها اینجا نمایش داده می‌شوند.",
                            Modifier.padding(18.dp), color = VaultMuted, fontSize = 13.sp, lineHeight = 20.sp
                        )
                    }
                } else {
                    vaultFiles.forEach { file ->
                        Surface(Modifier.fillMaxWidth(), color = VaultPanel, shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(file.displayName, color = VaultSilver, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${formatFileSize(file.sizeBytes)}  •  ${formatJalaliDate(file.createdAtEpochMs, "yyyy/MM/dd HH:mm")}",
                                    color = VaultMuted, fontSize = 11.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        enabled = !isEncrypting && !isDecrypting,
                                        onClick = {
                                            selectedForDecryption = listOf(SelectedDocument(file.uri, true, false))
                                            decryptPassword = ""
                                            operationError = null
                                            showDecryptionDialog = true
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("رمزگشایی") }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                launchOutputShare(context, file.uri.toString(), file.displayName, "application/octet-stream")
                                            }.onFailure { operationError = "اشتراک‌گذاری فایل انجام نشد." }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("اشتراک‌گذاری") }
                                }
                            }
                        }
                    }
                }
                Text(
                    "توجه: با حذف برنامه یا پاک‌کردن داده‌های آن، فایل‌های این گاوصندوق نیز حذف می‌شوند.",
                    color = VaultMuted, fontSize = 11.sp, lineHeight = 17.sp
                )
            }

            if (selectedTab == VaultixTab.OPERATIONS) {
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
                            Text(if (isEncrypting) "  در حال رمزگذاری فایل " + (batchProgress?.first ?: 0) + " از " + (batchProgress?.second ?: 0) + "…" else "  در حال رمزگشایی فایل " + (batchProgress?.first ?: 0) + " از " + (batchProgress?.second ?: 0) + "…", color = VaultSilver, fontSize = 13.sp)
                        }
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = VaultBlue,
                            trackColor = VaultNavy
                        )
                        Text(
                            "برنامه Vaultix را باز نگه دارید. فایل اصلی تغییری نمی‌کند.",
                            color = VaultMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            batchStatus?.let { message ->
                StatusCard(title = "پایان پردازش دسته‌ای", message = message, success = batchFailures.isEmpty())
            }
            batchFailures.takeIf { it.isNotEmpty() }?.let { failures ->
                StatusCard(title = "فایل‌های نیازمند رسیدگی", message = failures.joinToString("\n"), success = false)
            }

            operationError?.let { message ->
                StatusCard(title = "عملیات کامل نشد", message = message, success = false)
            }

            recoveryNotice?.let { (message, safe) ->
                StatusCard(
                    title = if (safe) "بازیابی انجام شد" else "بازیابی نیازمند رسیدگی است",
                    message = message,
                    success = safe
                )
            }
            if (sourceDeletionRecoveryPending) {
                OutlinedButton(
                    onClick = {
                        historyFilter = "ATTENTION"
                        selectedTab = VaultixTab.HISTORY
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("نمایش سوابق بازیابی")
                }
            }

            if (openBatches.isNotEmpty()) {
                Surface(modifier = Modifier.fillMaxWidth(), color = VaultPanel, shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("صف فایل‌های ذخیره‌شده", color = VaultSilver, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        openBatches.forEach { entry ->
                            val completedCount = entry.items.count { it.status == BatchQueueItemStatus.COMPLETED }
                            val kind = if (entry.batch.type == BatchQueueType.LOCK) "رمزگذاری" else "رمزگشایی"
                            val state = when (entry.batch.status) {
                                BatchQueueStatus.READY -> "آماده"
                                BatchQueueStatus.RUNNING -> "در حال اجرا"
                                BatchQueueStatus.PAUSED_NEEDS_PASSWORD -> "متوقف‌شده — ورود گذرواژه لازم است"
                                BatchQueueStatus.NEEDS_ATTENTION -> "نیازمند رسیدگی"
                                BatchQueueStatus.COMPLETED_WITH_ERRORS -> "پایان با خطا"
                                BatchQueueStatus.COMPLETED -> "تکمیل‌شده"
                                BatchQueueStatus.CANCELLED -> "لغوشده"
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("$kind · $state · $completedCount از ${entry.items.size} تکمیل‌شده", color = VaultBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                entry.items.forEach { item ->
                                    val itemState = when (item.status) {
                                        BatchQueueItemStatus.QUEUED -> "در صف"
                                        BatchQueueItemStatus.PROCESSING -> "متوقف‌شده — نیازمند بررسی"
                                        BatchQueueItemStatus.COMPLETED -> "تکمیل‌شده"
                                        BatchQueueItemStatus.FAILED -> "ناموفق"
                                        BatchQueueItemStatus.NEEDS_PERMISSION -> "نیازمند دسترسی"
                                        BatchQueueItemStatus.NEEDS_REVIEW -> "نیازمند بررسی"
                                    }
                                    Text("• ${item.displayName} — $itemState", color = if (item.status == BatchQueueItemStatus.NEEDS_REVIEW || item.status == BatchQueueItemStatus.NEEDS_PERMISSION || item.status == BatchQueueItemStatus.FAILED) VaultSilver else VaultMuted, fontSize = 11.sp)
                                    if (item.status == BatchQueueItemStatus.NEEDS_REVIEW) {
                                        Text(
                                            "این فایل به‌صورت خودکار دوباره اجرا نمی‌شود؛ سوابق عملیات نشان می‌دهد پیش از ادامه به بررسی دستی نیاز دارد. پیش از هر اقدامی جزئیات عملیات ثبت‌شده را ببینید.",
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
                                                Text("نمایش جزئیات عملیات")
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
                                                                    operationDetailsLoadError = "جزئیات عملیات ثبت‌شده پیدا نشد."
                                                                }
                                                            } catch (_: Exception) {
                                                                operationDetailsLoadError = "بارگذاری جزئیات عملیات انجام نشد. دوباره تلاش کنید."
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
                                                            "در حال بارگذاری عملیات..."
                                                        } else {
                                                            "بارگذاری جزئیات عملیات"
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
                                                    "شناسه عملیات در دسترس نیست؛ بنابراین جزئیات آن بارگذاری نمی‌شود.",
                                                    color = VaultMuted,
                                                    fontSize = 9.sp,
                                                    lineHeight = 13.sp
                                                )
                                            }
                                            Text(
                                                buildString {
                                                    append("شناسه عملیات: ")
                                                    append(operationId ?: "نامشخص")
                                                    item.errorCode?.let { append(" · خطا: ").append(it) }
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
                                            Text("انتخاب دوباره همان فایل")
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
                                        Text(if (entry.batch.type == BatchQueueType.LOCK) "ادامه رمزگذاری" else "ادامه رمزگشایی")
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
                        Text("فایل رمزگذاری و صحت‌سنجی شد", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(result.outputDisplayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "نسخه رمزگذاری‌شده ذخیره شد. فایل اصلی بدون تغییر باقی مانده است.",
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
                                    .onFailure { operationError = "فایل رمزگذاری‌شده ذخیره شد، اما برنامه‌ای برای بازکردن آن پیدا نشد." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("بازکردن فایل رمزگذاری‌شده")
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
                                    operationError = "فایل رمزگذاری‌شده ذخیره شد، اما اشتراک‌گذاری آغاز نشد."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("اشتراک‌گذاری فایل رمزگذاری‌شده")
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
                        Text("فایل بازیابی و صحت‌سنجی شد", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(result.outputDisplayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "فایل بازیابی‌شده تأیید و ذخیره شد. نسخه رمزگذاری‌شده اصلی بدون تغییر باقی مانده است.",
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
                                    .onFailure { operationError = "فایل بازیابی‌شده ذخیره شد، اما برنامه‌ای برای بازکردن آن پیدا نشد." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("بازکردن فایل بازیابی‌شده")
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
                                    operationError = "فایل بازیابی‌شده ذخیره شد، اما اشتراک‌گذاری آغاز نشد."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("اشتراک‌گذاری فایل بازیابی‌شده")
                        }
                    }
                }
            }

            }

            if (selectedTab == VaultixTab.HISTORY) {
            OperationHistorySection(
                operations = filteredOperations,
                totalOperations = recentOperations.size,
                historyQuery = historyQuery,
                onHistoryQueryChange = { historyQuery = it },
                historyFilter = historyFilter,
                onHistoryFilterChange = { historyFilter = it },
                onSelectOperation = { selectedHistoryEntry = it }
            )

            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(VaultPanel).padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            VaultixTab.values().forEach { tab ->
                Column(
                    modifier = Modifier.weight(1f).clickable { selectedTab = tab }.padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(tab.symbol, color = if (selectedTab == tab) VaultBlue else VaultMuted, fontSize = 19.sp)
                    Text(
                        tab.label,
                        color = if (selectedTab == tab) VaultSilver else VaultMuted,
                        fontSize = 10.sp,
                        fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
      }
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
            fileName = if (resumeBatchId != null) "دسته رمزگشایی ذخیره‌شده" else selectedForDecryption.let { if (it.size == 1) it.first().uri.lastPathSegment ?: "فایل رمزگذاری‌شده" else it.size.toString() + " فایل رمزگذاری‌شده" },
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
            fileName = if (resumeBatchId != null) "دسته رمزگذاری ذخیره‌شده" else selectedForEncryption.let { if (it.size == 1) it.first().uri.lastPathSegment ?: "فایل انتخاب‌شده" else it.size.toString() + " فایل" },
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
    val strengthLabel = when (assessment.strength.name) {
        "WEAK" -> "ضعیف"
        "FAIR" -> "متوسط"
        "STRONG" -> "قوی"
        else -> "نامشخص"
    }
    val passwordsMatch = password == confirmPassword
    val canEncrypt = assessment.isValid && passwordsMatch

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    AlertDialog(
        modifier = Modifier.imePadding(),
        onDismissRequest = onDismiss,
        title = { Text("محافظت از این فایل") },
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
                    label = { Text("گذرواژه") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Text(
                    text = if (password.isEmpty()) {
                        "گذرواژه باید دست‌کم ۸ بایت UTF-8 باشد و به بزرگی و کوچکی حروف حساس است."
                    } else if (!assessment.isValid) {
                        passwordAssessmentMessage(assessment)
                    } else {
                        "قدرت گذرواژه: $strengthLabel"
                    },
                    color = if (assessment.isValid) VaultBlue else VaultMuted,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = onConfirmPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("تکرار گذرواژه") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (confirmPassword.isNotEmpty() && !passwordsMatch) {
                    Text("گذرواژه‌ها یکسان نیستند.", color = Color(0xFFFF8A80), fontSize = 11.sp)
                }
                Text(
                    "اگر گذرواژه را فراموش کنید، Vaultix نمی‌تواند آن را بازیابی کند. آن را در جای امنی نگه دارید.",
                    color = VaultMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onEncrypt, enabled = canEncrypt) {
                Text("رمزگذاری فایل")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
    }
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
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    AlertDialog(
        modifier = Modifier.imePadding(),
        onDismissRequest = onDismiss,
        title = { Text("بازکردن قفل فایل") },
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
                    label = { Text("گذرواژه") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Text(
                    "همان گذرواژه‌ای را وارد کنید که هنگام رمزگذاری این فایل استفاده شد.",
                    color = VaultMuted,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onDecrypt, enabled = assessment.isValid) {
                Text("رمزگشایی فایل")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
    }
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
                Text("انتخاب‌شده: $selected", color = VaultBlue, fontSize = 11.sp, maxLines = 2)
                Text(
                    if (permissionRetained == true) {
                        "دسترسی خواندن برای عملیات بعدی حفظ شده است"
                    } else {
                        "ممکن است پس از خروج از برنامه لازم باشد دوباره دسترسی بدهید"                    },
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
                Text("فعالیت‌های اخیر", color = VaultSilver, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("نمایش $totalOperations عملیات", color = VaultMuted, fontSize = 10.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("تکمیل‌شده: $completedCount", color = VaultBlue, fontSize = 10.sp)
                Text("نیازمند رسیدگی: $attentionCount", color = if (attentionCount > 0) Color(0xFFFFB4AB) else VaultMuted, fontSize = 10.sp)
            }
            OutlinedTextField(
                value = historyQuery,
                onValueChange = onHistoryQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("جست‌وجوی نام فایل، شناسه عملیات یا خطا") }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("ALL" to "همه", "ENCRYPT" to "رمزگذاری", "DECRYPT" to "رمزگشایی", "ATTENTION" to "نیازمند رسیدگی")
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
                        "عملیاتی با این جست‌وجو یا فیلتر پیدا نشد."
                    } else {
                        "سوابق عملیات فایل‌ها اینجا نمایش داده می‌شود."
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
    val action = if (operation.type == OperationType.LOCK) "رمزگذاری‌شده" else "رمزگشایی‌شده"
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
                if (operation.type == OperationType.LOCK) "رمزگذاری فایل" else "رمزگشایی فایل",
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
        Text("برای دیدن جزئیات عملیات لمس کنید", color = VaultBlue.copy(alpha = 0.75f), fontSize = 9.sp)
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
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (operation.type == OperationType.LOCK) "جزئیات رمزگذاری" else "جزئیات رمزگشایی", color = VaultSilver) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailLine("وضعیت", operationStatusLabel(operation.status))
                DetailLine("زمان ایجاد", created)
                DetailLine("آخرین به‌روزرسانی", updated)
                DetailLine("مدت زمان", duration)
                DetailLine("شناسه عملیات", operation.id)
                operation.errorCode?.let { code ->
                    DetailLine("کد خطا", code)
                    Text(errorCodeDescription(code), color = Color(0xFFFFB4AB), fontSize = 11.sp, lineHeight = 16.sp)
                }
                if (canRecoverSourceDeletion) {
                    Text(
                        "هیچ فایلی به‌صورت خودکار حذف نمی‌شود. پس از واردکردن گذرواژه و انتخاب «بررسی و ادامه»، خروجی رمزگذاری‌شده دوباره بررسی می‌شود و سپس فقط حذف همان فایل اصلی انجام می‌گیرد. رمزگذاری تکرار نخواهد شد.",
                        color = VaultMuted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    OutlinedTextField(
                        value = recoveryPassword,
                        onValueChange = { recoveryPassword = it; recoveryMessage = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("گذرواژه اصلی رمزگذاری") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    recoveryMessage?.let {
                        Text(it, color = Color(0xFFFFB4AB), fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
                entry.items.forEachIndexed { index, item ->
                    if (entry.items.size > 1) Text("فایل ${index + 1}", color = VaultBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    DetailLine("نام فایل", item.originalDisplayName)
                    DetailLine("وضعیت فایل", item.status.name.replace('_', ' '))
                    DetailLine("نوع", item.mimeType ?: "نامشخص")
                    DetailLine("حجم", item.expectedSizeBytes?.let(::formatFileSize) ?: "نامشخص")
                    item.errorCode?.let { code ->
                        DetailLine("خطای فایل", code)
                        Text(errorCodeDescription(code), color = Color(0xFFFFB4AB), fontSize = 11.sp)
                    }
                }
                Text("برای حفظ حریم خصوصی، نشانی فایل و مسیرهای داخلی نمایش داده نمی‌شوند.", color = VaultMuted, fontSize = 10.sp, lineHeight = 14.sp)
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
                                recoveryMessage = "در حال بررسی اصالت خروجی رمزگذاری‌شده…"
                                val enteredPassword = recoveryPassword
                                recoveryPassword = ""
                                try {
                                    recoveryMessage = when (onRecoverSourceDeletion(operation.id, enteredPassword).state) {
                                        InterruptedSourceDeletionState.COMPLETED ->
                                            "تأیید شد. فایل اصلی با موفقیت حذف شد."
                                        InterruptedSourceDeletionState.SOURCE_ALREADY_MISSING ->
                                            "تأیید شد. فایل اصلی از قبل وجود نداشت."
                                        InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE ->
                                            "فایل اصلی حفظ شد. دسترسی منبع را بررسی و دوباره تلاش کنید."
                                        InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED ->
                                            "تأیید اصالت ناموفق بود. فایل اصلی حذف نشد."
                                        InterruptedSourceDeletionState.JOURNAL_REJECTED,
                                        InterruptedSourceDeletionState.OPERATION_NOT_FOUND,
                                        InterruptedSourceDeletionState.UNSUPPORTED_OPERATION ->
                                            "بازیابی رد شد. فایل اصلی حذف نشد."
                                    }
                                } catch (cancelled: CancellationException) {
                                    recoveryMessage = "بازیابی متوقف شد. پیش از تلاش دوباره، جزئیات عملیات و وضعیت ذخیره‌شده را بررسی کنید."
                                    throw cancelled
                                } catch (_: Exception) {
                                    recoveryMessage = "بازیابی ناموفق بود. پیش از تلاش دوباره، جزئیات عملیات و وضعیت ذخیره‌شده را بررسی کنید."
                                } finally {
                                    recoveryInProgress = false
                                }
                            }
                        }
                    ) {
                        Text(if (recoveryInProgress) "در حال بررسی…" else "بررسی و ادامه")
                    }
                }
                TextButton(onClick = onDismiss) { Text("بستن") }
            }
        },
        containerColor = VaultPanel,
        titleContentColor = VaultSilver,
        textContentColor = Color.White
    )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = VaultMuted, fontSize = 10.sp)
        Text(value, color = VaultSilver, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

private fun passwordAssessmentMessage(assessment: ir.behnamghafari.vaultix.crypto.Vlt1PasswordAssessment): String = when {
    assessment.utf8Length == 0 -> "گذرواژه را وارد کنید."
    assessment.utf8Length < Vlt1PasswordPolicy.MIN_UTF8_BYTES ->
        "گذرواژه باید دست‌کم ${Vlt1PasswordPolicy.MIN_UTF8_BYTES} بایت UTF-8 باشد."
    assessment.utf8Length > Vlt1PasswordPolicy.MAX_UTF8_BYTES ->
        "گذرواژه از حد مجاز طولانی‌تر است."
    else -> "گذرواژه معتبر نیست."
}

private fun formatJalaliDate(timestamp: Long, pattern: String): String {
    val persianLocale = android.icu.util.ULocale("fa_IR@calendar=persian")
    val formatter = android.icu.text.SimpleDateFormat(pattern, persianLocale)
    return formatter.format(java.util.Date(timestamp))
}

private fun formatOperationDuration(startedAt: Long, finishedAt: Long): String {
    val totalSeconds = ((finishedAt - startedAt).coerceAtLeast(0L)) / 1_000L
    return when {
        totalSeconds < 60L -> "$totalSeconds ثانیه"
        totalSeconds < 3_600L -> "${totalSeconds / 60L} دقیقه و ${totalSeconds % 60L} ثانیه"
        else -> "${totalSeconds / 3_600L} ساعت و ${(totalSeconds % 3_600L) / 60L} دقیقه"
    }
}

private fun operationStatusLabel(status: OperationStatus): String = when (status) {
    OperationStatus.PENDING -> "در انتظار"
    OperationStatus.ENCRYPTING -> "در حال رمزگذاری"
    OperationStatus.OUTPUT_VERIFIED -> "خروجی تأیید شد"
    OperationStatus.SOURCE_DELETE_REQUESTED -> "حذف فایل اصلی در انتظار"
    OperationStatus.SOURCE_REMOVED -> "فایل اصلی حذف شد"
    OperationStatus.DECRYPTING -> "در حال رمزگشایی"
    OperationStatus.RESTORED_OUTPUT_VERIFIED -> "فایل بازیابی‌شده تأیید شد"
    OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED -> "حذف نسخه رمزگذاری‌شده در انتظار"
    OperationStatus.ENCRYPTED_SOURCE_REMOVED -> "نسخه رمزگذاری‌شده حذف شد"
    OperationStatus.COMPLETED -> "تکمیل‌شده"
    OperationStatus.ENCRYPTION_FAILED_RETRYABLE -> "رمزگذاری ناموفق؛ امکان تلاش دوباره"
    OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE -> "پاک‌سازی فایل مبدأ قابل تکرار است"
    OperationStatus.DECRYPTION_FAILED_RETRYABLE -> "رمزگشایی ناموفق؛ امکان تلاش دوباره"
    OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE -> "پاک‌سازی فایل رمزگذاری‌شده قابل تکرار است"
    OperationStatus.RECOVERY_REQUIRED -> "نیازمند بازیابی"
}

private fun operationItemStatusLabel(status: OperationItemStatus): String = when (status) {
    OperationItemStatus.PENDING -> "در انتظار"
    OperationItemStatus.PROCESSING -> "در حال پردازش"
    OperationItemStatus.OUTPUT_VERIFIED -> "خروجی تأیید شد"
    OperationItemStatus.SOURCE_DELETE_REQUESTED -> "حذف فایل اصلی در انتظار"
    OperationItemStatus.SOURCE_REMOVED -> "فایل اصلی حذف شد"
    OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE -> "پاک‌سازی فایل اصلی ناموفق"
    OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED -> "حذف نسخه رمزگذاری‌شده در انتظار"
    OperationItemStatus.ENCRYPTED_SOURCE_REMOVED -> "نسخه رمزگذاری‌شده حذف شد"
    OperationItemStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE -> "پاک‌سازی نسخه رمزگذاری‌شده ناموفق"
    OperationItemStatus.COMPLETED -> "تکمیل‌شده"
    OperationItemStatus.FAILED_RETRYABLE -> "ناموفق؛ قابل تکرار"
    OperationItemStatus.RECOVERY_REQUIRED -> "نیازمند بازیابی"
}

private fun errorCodeDescription(code: String): String = when (code) {
    "SOURCE_PERMISSION_DENIED" -> "اندروید دیگر به فایل انتخاب‌شده دسترسی نمی‌دهد. فایل را دوباره انتخاب کنید."
    "INVALID_INPUT" -> "فایل انتخاب‌شده یا ورودی ارائه‌شده معتبر نیست."
    "INSUFFICIENT_STORAGE" -> "فضای ذخیره‌سازی داخلی کافی نیست. فضا خالی کنید و دوباره تلاش کنید؛ فایل اصلی تغییر نکرده است."
    "STORAGE_IO_FAILED" -> "ذخیره‌سازی اندروید هنگام خواندن یا نوشتن خطا داد. فضای خالی و مجوزها را بررسی کنید."
    "ENCRYPTION_OR_PUBLISH_FAILED" -> "رمزگذاری یا ذخیره امن خروجی کامل نشد."
    "INTERRUPTED_PENDING_OUTPUT_CLEANED" -> "برنامه هنگام عملیات متوقف شد. خروجی موقت متعلق به برنامه با ایمنی پاک‌سازی شد."
    "RECOVERY_REQUIRED_OUTPUT_RECONCILED" -> "خروجی نیمه‌تمام بررسی شد. امکان تکرار عملیات وجود دارد."
    else -> "این عملیات پیش از تکمیل متوقف شد. فایل اصلی عمداً تغییر داده نشده است."
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes بایت"
    val units = listOf("کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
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
        if (privateVaultFile(context, uri) != null) return true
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