package ir.behnamghafari.vaultix.operations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.UUID

class OperationIdentityPolicyTest {
    @Test fun suppliedCanonicalUuidIsPreserved() {
        val id = UUID.randomUUID().toString()
        assertEquals(id, OperationIdentityPolicy.resolve(id))
    }

    @Test fun missingIdentityCreatesUuid() {
        val id = OperationIdentityPolicy.resolve(null)
        assertEquals(id, UUID.fromString(id).toString())
    }

    @Test fun blankAndNonCanonicalIdentitiesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { OperationIdentityPolicy.resolve("") }
        assertThrows(IllegalArgumentException::class.java) { OperationIdentityPolicy.resolve("not-a-uuid") }
        val upper = UUID.randomUUID().toString().uppercase()
        assertThrows(IllegalArgumentException::class.java) { OperationIdentityPolicy.resolve(upper) }
    }
}
