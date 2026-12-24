package ir.behnamghafari.vaultix.operations

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationStateMachineTest {
    @Test fun lockMustVerifyOutputBeforeRequestingSourceDeletion() {
        assertTrue(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationStatus.OUTPUT_VERIFIED))
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationStatus.SOURCE_DELETE_REQUESTED))
    }

    @Test fun unlockMustVerifyRestoredOutputBeforeDeletingEncryptedSource() {
        assertTrue(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.DECRYPTING, OperationStatus.RESTORED_OUTPUT_VERIFIED))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.DECRYPTING, OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED))
    }

    @Test fun verifiedOutputsCanCompleteWithoutDeletingOriginalSources() {
        assertTrue(OperationStateMachine.canTransition(
            OperationType.LOCK, OperationStatus.OUTPUT_VERIFIED, OperationStatus.COMPLETED
        ))
        assertTrue(OperationStateMachine.canTransition(
            OperationType.UNLOCK, OperationStatus.RESTORED_OUTPUT_VERIFIED, OperationStatus.COMPLETED
        ))
    }

    @Test fun completedOperationsAreTerminal() {
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.COMPLETED, OperationStatus.RECOVERY_REQUIRED))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.COMPLETED, OperationStatus.RECOVERY_REQUIRED))
    }

    @Test fun lockRetryResumesAtTheStageThatFailed() {
        assertTrue(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.ENCRYPTION_FAILED_RETRYABLE, OperationStatus.ENCRYPTING))
        assertTrue(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, OperationStatus.SOURCE_DELETE_REQUESTED))
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, OperationStatus.ENCRYPTING))
    }

    @Test fun unlockRetryResumesAtTheStageThatFailed() {
        assertTrue(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.DECRYPTION_FAILED_RETRYABLE, OperationStatus.DECRYPTING))
        assertTrue(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, OperationStatus.DECRYPTING))
    }

    @Test fun lockCannotUseUnlockTransitions() {
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationStatus.RESTORED_OUTPUT_VERIFIED))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.DECRYPTING, OperationStatus.OUTPUT_VERIFIED))
    }

    @Test fun recoveryRequiredCannotAdvanceWithoutReconciliation() {
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.RECOVERY_REQUIRED, OperationStatus.ENCRYPTING))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.RECOVERY_REQUIRED, OperationStatus.DECRYPTING))
    }
}
