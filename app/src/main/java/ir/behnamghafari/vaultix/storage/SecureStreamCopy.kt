package ir.behnamghafari.vaultix.storage

import java.io.InputStream
import java.io.OutputStream

/**
 * Bounded stream copy for private staging and MediaStore publication.
 *
 * The reusable transfer buffer is wiped on every exit path. Neither stream is
 * closed here; callers retain explicit ownership and should wrap streams in use.
 */
internal object SecureStreamCopy {
    fun copy(
        input: InputStream,
        output: OutputStream,
        bufferSize: Int = DEFAULT_BUFFER_SIZE,
        beforeWrite: (bytesCopied: Long, nextChunkBytes: Int) -> Unit = { _, _ -> }
    ): Long {
        require(bufferSize > 0) { "Buffer size must be positive" }
        val buffer = ByteArray(bufferSize)
        var total = 0L
        try {
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) {
                    // Defend against unusual providers that return zero for a
                    // non-empty read request; still guarantee forward progress.
                    val single = input.read()
                    if (single < 0) break
                    val nextTotal = Math.addExact(total, 1L)
                    beforeWrite(total, 1)
                    output.write(single)
                    total = nextTotal
                } else {
                    val nextTotal = Math.addExact(total, count.toLong())
                    beforeWrite(total, count)
                    output.write(buffer, 0, count)
                    total = nextTotal
                }
            }
            return total
        } finally {
            buffer.fill(0)
        }
    }
}
