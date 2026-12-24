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

    @Test fun completedOperationsAreTerminal() {
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.COMPLETED, OperationStatus.RECOVERY_REQUIRED))
        assertFalse(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.COMPLETED, OperationStatus.FAILED_RETRYABLE))
    }

    @Test fun retryableFailureResumesAtTheCorrectCryptoStage() {
        assertTrue(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.FAILED_RETRYABLE, OperationStatus.ENCRYPTING))
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.FAILED_RETRYABLE, OperationStatus.DECRYPTING))
        assertTrue(OperationStateMachine.canTransition(OperationType.UNLOCK, OperationStatus.FAILED_RETRYABLE, OperationStatus.DECRYPTING))
    }

    @Test fun recoveryRequiredCannotAdvanceWithoutReconciliation() {
        assertFalse(OperationStateMachine.canTransition(OperationType.LOCK, OperationStatus.RECOVERY_REQUIRED, OperationStatus.ENCRYPTING))
    }
}
