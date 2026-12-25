package ir.behnamghafari.vaultix.storage

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateVaultOutputPublisherTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun publishesOnlyAfterPrivateCopyIsCompleteAndAuthenticated() = runBlocking {
        val vault = temporaryFolder.newFolder("vault")
        val source = temporaryFolder.newFile("source.tmp").apply {
            writeBytes("verified encrypted payload".toByteArray())
        }
        val password = "test-pass-123".toByteArray()
        var recordedUri: String? = null
        var targetWasAbsentWhenJournaled = false
        val publisher = PrivateVaultOutputPublisher(vault) { file ->
            "content://ir.behnamghafari.vaultix.files/vault/${file.name}"
        }

        val uri = publisher.publish(
            encryptedSource = source,
            operationItemId = "operation-item-1",
            displayName = "private-test.vltx",
            passwordUtf8 = password,
            verifier = StorageOutputVerifier { outputUri, suppliedPassword ->
                val target = File(vault, outputUri.substringAfterLast('/'))
                target.isFile &&
                    target.readBytes().contentEquals(source.readBytes()) &&
                    suppliedPassword.contentEquals(password)
            },
            persistPendingUri = { pending ->
                recordedUri = pending
                targetWasAbsentWhenJournaled = !File(vault, "private-test.vltx").exists()
                true
            }
        )

        assertEquals(recordedUri, uri)
        assertTrue(targetWasAbsentWhenJournaled)
        assertTrue(File(vault, "private-test.vltx").isFile)
        assertEquals(listOf("private-test.vltx"), vault.listFiles()!!.filter { it.isFile }.map { it.name })
        password.fill(0)
    }

    @Test
    fun removesItsOwnPrivateOutputWhenAuthenticationFails() = runBlocking {
        val vault = temporaryFolder.newFolder("vault")
        val source = temporaryFolder.newFile("source.tmp").apply {
            writeBytes("payload".toByteArray())
        }
        val publisher = PrivateVaultOutputPublisher(vault) { file ->
            "content://ir.behnamghafari.vaultix.files/vault/${file.name}"
        }

        runCatching {
            publisher.publish(
                encryptedSource = source,
                operationItemId = "operation-item-2",
                displayName = "rejected.vltx",
                passwordUtf8 = "pass1234".toByteArray(),
                verifier = StorageOutputVerifier { _, _ -> false },
                persistPendingUri = { true }
            )
        }

        assertFalse(File(vault, "rejected.vltx").exists())
        assertTrue(vault.listFiles()!!.isEmpty())
    }

    @Test
    fun doesNotWriteAnythingWhenJournalRejectsThePrivateUri() = runBlocking {
        val vault = temporaryFolder.newFolder("vault")
        val source = temporaryFolder.newFile("source.tmp").apply {
            writeBytes("payload".toByteArray())
        }
        val publisher = PrivateVaultOutputPublisher(vault) { file ->
            "content://ir.behnamghafari.vaultix.files/vault/${file.name}"
        }

        runCatching {
            publisher.publish(
                encryptedSource = source,
                operationItemId = "operation-item-3",
                displayName = "not-published.vltx",
                passwordUtf8 = "pass1234".toByteArray(),
                verifier = StorageOutputVerifier { _, _ -> true },
                persistPendingUri = { false }
            )
        }

        assertTrue(vault.listFiles()!!.isEmpty())
    }
}
