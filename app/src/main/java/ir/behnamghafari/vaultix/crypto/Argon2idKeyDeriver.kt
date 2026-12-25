package ir.behnamghafari.vaultix.crypto

import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import com.lambdapioneer.argon2kt.Argon2Version
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.Semaphore

/**
 * Argon2id v1.3 key derivation for VLT1.
 *
 * Call from a background thread. Only one memory-hard derivation is allowed
 * concurrently so multiple selected files cannot multiply the KDF memory cost.
 * The caller owns and must wipe the returned key after its final cryptographic use.
 */
class Argon2idKeyDeriver(
    private val argon2Provider: () -> Argon2Kt = { Argon2Kt() }
) : Vlt1KeyDeriver {
    override fun derive(
        passwordUtf8: ByteArray,
        salt: ByteArray,
        memoryKiB: Int,
        iterations: Int,
        parallelism: Int
    ): ByteArray {
        require(passwordUtf8.isNotEmpty()) { "Password must not be empty" }
        require(passwordUtf8.size <= MAX_PASSWORD_BYTES) { "Password is too long" }
        require(salt.size == Vlt1Header.SALT_SIZE) { "VLT1 salt must be 16 bytes" }
        require(memoryKiB in Vlt1Header.MIN_MEMORY_KIB..Vlt1Header.MAX_MEMORY_KIB)
        require(iterations in Vlt1Header.MIN_ITERATIONS..Vlt1Header.MAX_ITERATIONS)
        require(parallelism in Vlt1Header.MIN_PARALLELISM..Vlt1Header.MAX_PARALLELISM)

        kdfPermit.acquire()
        var passwordBuffer: ByteBuffer? = null
        var saltBuffer: ByteBuffer? = null
        var rawKey: ByteBuffer? = null
        var encoded: ByteBuffer? = null
        try {
            // Allocate only after entering the protected region: even an allocation
            // failure must wipe anything already allocated and release the KDF permit.
            val passwordInput = ByteBuffer.allocateDirect(passwordUtf8.size)
            passwordBuffer = passwordInput
            val saltInput = ByteBuffer.allocateDirect(salt.size)
            saltBuffer = saltInput
            passwordInput.put(passwordUtf8).position(0)
            saltInput.put(salt).position(0)

            val result = argon2Provider().hash(
                mode = Argon2Mode.ARGON2_ID,
                password = passwordBuffer,
                salt = saltBuffer,
                tCostInIterations = iterations,
                mCostInKibibyte = memoryKiB,
                parallelism = parallelism,
                hashLengthInBytes = KEY_SIZE,
                version = Argon2Version.V13
            )
            val keyBuffer = result.rawHash
            rawKey = keyBuffer
            encoded = result.encodedOutput
            val key = ByteArray(KEY_SIZE)
            keyBuffer.duplicate().apply { position(0) }.get(key)
            return key
        } finally {
            passwordBuffer?.let(::wipe)
            saltBuffer?.let(::wipe)
            rawKey?.let(::wipe)
            encoded?.let(::wipe)
            kdfPermit.release()
        }
    }

    private fun wipe(buffer: ByteBuffer) {
        buffer.clear()
        while (buffer.hasRemaining()) buffer.put(0)
        buffer.clear()
    }

    companion object {
        private const val KEY_SIZE = 32
        private const val MAX_PASSWORD_BYTES = 1024
        private val kdfPermit = Semaphore(1, true)

        fun newSalt(random: SecureRandom = SecureRandom()): ByteArray =
            ByteArray(Vlt1Header.SALT_SIZE).also(random::nextBytes)
    }
}
