package ir.behnamghafari.vaultix.operations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OperationRecoveryPlannerTest {
    private val sourceAndNoOutput = RecoveryEvidence(
        sourceExists = true,
        outputExists = false,
        outputCryptographicallyVerified = false
    )
    private val bothWithVerifiedOutput = RecoveryEvidence(
        sourceExists = true,
        outputExists = true,
        outputCryptographicallyVerified = true
    )
    private val verifiedOutputOnly = RecoveryEvidence(
        sourceExists = false,
        outputExists = true,
        outputCryptographicallyVerified = true
    )
    private val sourceAndUnverifiedOutput = RecoveryEvidence(
        sourceExists = true,
        outputExists = true,
        outputCryptographicallyVerified = false
    )
    private val sourceAndPendingOutput = RecoveryEvidence(
        sourceExists = true,
        outputExists = true,
        outputCryptographicallyVerified = false,
        outputPending = true
    )

    @Test fun lockRestartsEncryptionOnlyWhenSourceExistsAndNoOutputWasPublished() {
        assertEquals(
            RecoveryAction.RETRY_ENCRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTING,
                sourceAndNoOutput
            )
        )
    }

    @Test fun lockCleansOnlyPendingOutputBeforeRetryingEncryption() {
        assertEquals(
            RecoveryAction.CLEANUP_PENDING_OUTPUT_AND_RETRY_ENCRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTING,
                sourceAndPendingOutput
            )
        )
    }

    @Test fun pendingOutputWithoutSourceRequiresManualRecovery() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTING,
                sourceAndPendingOutput.copy(sourceExists = false)
            )
        )
    }

    @Test fun failedEncryptionCleansPendingOutputBeforeRetrying() {
        assertEquals(
            RecoveryAction.CLEANUP_PENDING_OUTPUT_AND_RETRY_ENCRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTION_FAILED_RETRYABLE,
                sourceAndPendingOutput
            )
        )
    }

    @Test fun pendingEvidenceCannotReferToMissingOutput() {
        assertThrows(IllegalArgumentException::class.java) {
            RecoveryEvidence(
                sourceExists = true,
                outputExists = false,
                outputCryptographicallyVerified = false,
                outputPending = true
            )
        }
    }

    @Test fun pendingOutputCannotAlsoBeMarkedVerified() {
        assertThrows(IllegalArgumentException::class.java) {
            RecoveryEvidence(
                sourceExists = true,
                outputExists = true,
                outputCryptographicallyVerified = true,
                outputPending = true
            )
        }
    }

    @Test fun lockPersistsVerifiedStageBeforeRequestingDeletion() {
        assertEquals(
            RecoveryAction.MARK_OUTPUT_VERIFIED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTING,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun failedEncryptionWithUnexpectedVisibleOutputRequiresManualRecovery() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.ENCRYPTION_FAILED_RETRYABLE,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun lockNeverDeletesSourceWithoutVerifiedOutput() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.SOURCE_DELETE_REQUESTED,
                sourceAndUnverifiedOutput
            )
        )
    }

    @Test fun lockRetriesOnlyDeletionWhenOutputIsVerified() {
        assertEquals(
            RecoveryAction.RETRY_SOURCE_DELETION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun lockRecognizesSourceAlreadyRemovedAfterVerifiedOutput() {
        assertEquals(
            RecoveryAction.MARK_SOURCE_REMOVED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.SOURCE_DELETE_REQUESTED,
                verifiedOutputOnly
            )
        )
    }


    @Test fun interruptedUnlockCleansOnlyTheJournaledPendingOutputBeforeRetry() {
        assertEquals(
            RecoveryAction.CLEANUP_PENDING_OUTPUT_AND_RETRY_DECRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTING,
                sourceAndPendingOutput
            )
        )
    }

    @Test fun interruptedUnlockWithVisibleUnverifiedOutputRequiresManualRecovery() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTING,
                sourceAndUnverifiedOutput
            )
        )
    }

    @Test fun interruptedUnlockWithoutOutputCanRetryFromEncryptedSource() {
        assertEquals(
            RecoveryAction.RETRY_DECRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTING,
                sourceAndNoOutput
            )
        )
    }

    @Test fun unlockRetriesDecryptionOnlyWhenEncryptedSourceExistsAndNoOutputExists() {
        assertEquals(
            RecoveryAction.RETRY_DECRYPTION,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTION_FAILED_RETRYABLE,
                sourceAndNoOutput
            )
        )
    }

    @Test fun unlockPersistsVerifiedRestoreStageBeforeRequestingDeletion() {
        assertEquals(
            RecoveryAction.MARK_RESTORED_OUTPUT_VERIFIED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTING,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun failedDecryptionWithUnexpectedOutputRequiresManualRecovery() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.DECRYPTION_FAILED_RETRYABLE,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun unlockNeverDeletesEncryptedSourceWithoutVerifiedRestoredOutput() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED,
                sourceAndUnverifiedOutput
            )
        )
    }

    @Test fun unlockRetriesOnlyEncryptedSourceDeletionWhenRestoredOutputIsVerified() {
        assertEquals(
            RecoveryAction.RETRY_ENCRYPTED_SOURCE_DELETION,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun unlockRecognizesEncryptedSourceAlreadyRemoved() {
        assertEquals(
            RecoveryAction.MARK_ENCRYPTED_SOURCE_REMOVED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED,
                verifiedOutputOnly
            )
        )
    }

    @Test fun completedOperationIsNeverReplayed() {
        assertEquals(
            RecoveryAction.NO_ACTION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.COMPLETED,
                verifiedOutputOnly
            )
        )
    }

    @Test fun recoveryRequiredStateIsNeverAutomaticallyAdvanced() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.UNLOCK,
                OperationStatus.RECOVERY_REQUIRED,
                verifiedOutputOnly
            )
        )
    }

    @Test fun requestedSourceDeletionWithVerifiedOutputAndExistingSourceRetriesOnlyDeletion() {
        assertEquals(
            RecoveryAction.RETRY_SOURCE_DELETION,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.SOURCE_DELETE_REQUESTED,
                bothWithVerifiedOutput
            )
        )
    }

    @Test fun requestedSourceDeletionWithMissingUnverifiedOutputRequiresManualRecovery() {
        assertEquals(
            RecoveryAction.RECOVERY_REQUIRED,
            OperationRecoveryPlanner.plan(
                OperationType.LOCK,
                OperationStatus.SOURCE_DELETE_REQUESTED,
                RecoveryEvidence(
                    sourceExists = false,
                    outputExists = true,
                    outputCryptographicallyVerified = false
                )
            )
        )
    }
}
