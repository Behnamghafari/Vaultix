package ir.behnamghafari.vaultix.crypto

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import ir.behnamghafari.vaultix.storage.StorageCapacityPolicy

data class Vlt1Metadata(
    val originalDisplayName: String,
    val mimeType: String?,
    val originalSizeBytes: Long,
    val originalModifiedTimeMillis: Long?
)

object Vlt1MetadataCodec {
    private val requiredKeys = setOf(
        "metadataVersion", "originalDisplayName", "mimeType",
        "originalSizeBytes", "originalModifiedTimeMillis"
    )

    fun encode(metadata: Vlt1Metadata): ByteArray {
        validate(metadata)
        val json = JSONObject()
            .put("metadataVersion", 1)
            .put("originalDisplayName", metadata.originalDisplayName)
            .put("mimeType", metadata.mimeType ?: JSONObject.NULL)
            .put("originalSizeBytes", metadata.originalSizeBytes)
            .put("originalModifiedTimeMillis", metadata.originalModifiedTimeMillis ?: JSONObject.NULL)
        return json.toString().toByteArray(StandardCharsets.UTF_8).also {
            require(it.size <= MAX_METADATA_BYTES - Vlt1AesGcm.TAG_SIZE_BYTES) {
                "Metadata exceeds the VLT1 limit"
            }
        }
    }

    fun decode(bytes: ByteArray): Vlt1Metadata {
        require(bytes.isNotEmpty() && bytes.size <= MAX_METADATA_BYTES) { "Invalid metadata size" }
        val text = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        val json = try {
            JSONObject(text)
        } catch (error: org.json.JSONException) {
            throw IllegalArgumentException("Invalid or duplicate-key VLT1 metadata", error)
        }
        val keys = json.keys().asSequence().toSet()
        require(keys == requiredKeys) { "Unsupported VLT1 metadata fields" }
        val versionValue = json.get("metadataVersion")
        require(versionValue is Int && versionValue == 1) { "Unsupported metadata version" }

        val nameValue = json.get("originalDisplayName")
        require(nameValue is String) { "Invalid original display name type" }

        val mimeValue = json.get("mimeType")
        require(mimeValue === JSONObject.NULL || mimeValue is String) { "Invalid MIME type" }
        val mime = if (mimeValue === JSONObject.NULL) null else mimeValue as String

        val sizeValue = json.get("originalSizeBytes")
        require(sizeValue is Int || sizeValue is Long) { "Invalid original file size type" }

        val modifiedValue = json.get("originalModifiedTimeMillis")
        require(modifiedValue === JSONObject.NULL || modifiedValue is Int || modifiedValue is Long) {
            "Invalid original modified time type"
        }
        val modified = if (modifiedValue === JSONObject.NULL) null else (modifiedValue as Number).toLong()

        val metadata = Vlt1Metadata(
            originalDisplayName = nameValue,
            mimeType = mime,
            originalSizeBytes = (sizeValue as Number).toLong(),
            originalModifiedTimeMillis = modified
        )
        validate(metadata)
        require(encode(metadata).contentEquals(bytes)) { "Non-canonical or duplicate-key VLT1 metadata" }
        return metadata
    }

    private fun validate(metadata: Vlt1Metadata) {
        val name = metadata.originalDisplayName
        require(name.isNotBlank() && name.length <= 255) { "Invalid original display name" }
        require(name != "." && name != ".." && name.none {
            it == '/' || it == '\\' || it == '\u0000' || it.isISOControl()
        }) {
            "Unsafe original display name"
        }
        require(metadata.mimeType == null || (
            metadata.mimeType.length <= 255 && metadata.mimeType.none { it.isWhitespace() || it.isISOControl() }
        )) { "Invalid MIME type" }
        require(metadata.originalSizeBytes >= 0) { "Invalid original file size" }
        require(metadata.originalModifiedTimeMillis == null || metadata.originalModifiedTimeMillis >= 0) {
            "Invalid original modified time"
        }
    }

    const val MAX_METADATA_BYTES = 64 * 1024
}

fun interface Vlt1KeyDeriver {
    fun derive(
        passwordUtf8: ByteArray,
        salt: ByteArray,
        memoryKiB: Int,
        iterations: Int,
        parallelism: Int
    ): ByteArray
}

data class VerifiedVlt1EncryptedFile(val file: File) : AutoCloseable {
    init {
        require(file.isFile) { "Verified encrypted staging file is missing" }
    }

    override fun close() {
        file.delete()
    }
}

data class VerifiedVlt1Plaintext(val file: File, val metadata: Vlt1Metadata) : AutoCloseable {
    override fun close() {
        file.delete()
    }
}

/**
 * VLT1 streaming container implementation.
 *
 * Decryption writes only to a caller-supplied private app directory and returns
 * the plaintext file only after every record, the final authenticator and EOF
 * have been verified. This class never deletes user-selected source files.
 */
class Vlt1Container(
    private val keyDeriver: Vlt1KeyDeriver = Argon2idKeyDeriver(),
    private val random: SecureRandom = SecureRandom(),
    private val availableSpaceBytes: (File) -> Long = { it.usableSpace }
) {
    fun encrypt(
        source: File,
        encryptedOutput: File,
        passwordUtf8: ByteArray,
        verificationTempDirectory: File,
        mimeType: String? = null
    ): File {
        require(source.isFile && source.canRead()) { "Source file is not readable" }
        require(source.canonicalFile != encryptedOutput.canonicalFile) { "Source and output must differ" }
        require(!encryptedOutput.exists()) { "Encrypted output already exists" }
        val parent = encryptedOutput.absoluteFile.parentFile
            ?: throw IllegalArgumentException("Output parent directory is required")
        require(parent.isDirectory && parent.canWrite()) { "Output directory is not writable" }

        val verified = encryptToVerifiedTemp(
            source = source,
            passwordUtf8 = passwordUtf8,
            verificationTempDirectory = verificationTempDirectory,
            stagingDirectory = parent,
            mimeType = mimeType
        )
        return verified.use {
            AtomicOutputPublisher.publishNoReplace(it.file, encryptedOutput)
        }
    }

    /**
     * Produces a complete VLT1 file in private app storage and authenticates it by
     * decrypting it back before returning. The returned file is not yet published
     * to a user-visible destination; callers must publish it transactionally and
     * close the handle to remove the private staging file.
     */
    fun encryptToVerifiedTemp(
        source: File,
        passwordUtf8: ByteArray,
        verificationTempDirectory: File,
        stagingDirectory: File,
        mimeType: String? = null,
        originalDisplayName: String = source.name,
        originalModifiedTimeMillis: Long? = source.lastModified().takeIf { it > 0 }
    ): VerifiedVlt1EncryptedFile {
        require(source.isFile && source.canRead()) { "Source file is not readable" }
        require(stagingDirectory.isDirectory && stagingDirectory.canWrite()) {
            "A private writable staging directory is required"
        }
        require(verificationTempDirectory.isDirectory && verificationTempDirectory.canWrite()) {
            "A private writable verification directory is required"
        }

        val header = newHeader()
        val sourceSizeBytes = source.length()
        val encryptedUpperBound = Vlt1StorageRequirements.encryptedOutputBytes(
            sourceSizeBytes, header.chunkSize
        )
        StorageCapacityPolicy.requireEncryptionCapacity(
            encryptedDirectory = stagingDirectory,
            verificationDirectory = verificationTempDirectory,
            encryptedBytes = encryptedUpperBound,
            verificationBytes = sourceSizeBytes,
            availableSpaceBytes = availableSpaceBytes
        )
        val tempOutput = File(stagingDirectory, "vaultix-${UUID.randomUUID()}.vltx.tmp")
        val metadata = Vlt1Metadata(
            originalDisplayName = originalDisplayName,
            mimeType = mimeType,
            originalSizeBytes = sourceSizeBytes,
            originalModifiedTimeMillis = originalModifiedTimeMillis
        )
        val metadataPlain = Vlt1MetadataCodec.encode(metadata)
        var keyForCleanup: ByteArray? = null
        var metadataCipherForCleanup: ByteArray? = null
        try {
            // Derive inside the protected region so metadata is wiped even if
            // the memory-hard KDF fails or cannot allocate its working buffers.
            val key = keyDeriver.derive(
                passwordUtf8, header.salt, header.memoryKiB, header.iterations, header.parallelism
            )
            keyForCleanup = key
            val fixedHeader = header.encode()
            val metadataLength = metadataPlain.size + Vlt1AesGcm.TAG_SIZE_BYTES
            val metadataCipher = Vlt1AesGcm.encrypt(
                key, Vlt1AesGcm.metadataNonce(header.noncePrefix),
                Vlt1AesGcm.metadataAad(fixedHeader, metadataLength), metadataPlain
            )
            metadataCipherForCleanup = metadataCipher
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            var nextIndex = 0L

            FileOutputStream(tempOutput).use { fileOut ->
                BufferedOutputStream(fileOut).use { out ->
                    out.write(fixedHeader)
                    writeInt(out, metadataCipher.size)
                    out.write(metadataCipher)

                    BufferedInputStream(FileInputStream(source)).use { input ->
                        val buffer = ByteArray(header.chunkSize)
                        try {
                            while (true) {
                                val count = readChunk(input, buffer)
                                if (count == 0) break
                                Vlt1RecordIndexPolicy.requireDataIndex(nextIndex)
                                val plain = if (count == buffer.size) buffer.copyOf() else buffer.copyOf(count)
                                try {
                                    digest.update(plain)
                                    totalBytes = Math.addExact(totalBytes, count.toLong())
                                    val recordHeader = recordHeader(nextIndex, count, FLAG_DATA)
                                    val cipherText = Vlt1AesGcm.encrypt(
                                        key,
                                        Vlt1AesGcm.payloadNonce(header.noncePrefix, nextIndex),
                                        Vlt1AesGcm.recordAad(fixedHeader, metadataCipher, recordHeader),
                                        plain
                                    )
                                    out.write(recordHeader)
                                    out.write(cipherText)
                                } finally {
                                    plain.fill(0)
                                }
                                nextIndex++
                            }
                        } finally {
                            buffer.fill(0)
                        }
                    }
                    require(totalBytes == metadata.originalSizeBytes) {
                        "Source file size changed during encryption"
                    }
                    Vlt1RecordIndexPolicy.requireFinalIndex(nextIndex)
                    val finalHeader = recordHeader(nextIndex, 0, FLAG_FINAL)
                    val finalTag = Vlt1AesGcm.encrypt(
                        key,
                        Vlt1AesGcm.payloadNonce(header.noncePrefix, nextIndex),
                        Vlt1AesGcm.recordAad(fixedHeader, metadataCipher, finalHeader),
                        ByteArray(0)
                    )
                    out.write(finalHeader)
                    out.write(finalTag)
                    out.flush()
                    fileOut.fd.sync()
                }
            }

            val verified = decryptToPrivateTemp(tempOutput, passwordUtf8, verificationTempDirectory)
            try {
                require(verified.metadata == metadata) { "Read-back metadata mismatch" }
                require(verified.file.length() == totalBytes) { "Read-back size mismatch" }
                val sourceDigest = digest.digest()
                try {
                    val verifiedDigest = Vlt1Sha256.compute(verified.file).digest
                    try {
                        require(MessageDigest.isEqual(sourceDigest, verifiedDigest)) {
                            "Read-back content mismatch"
                        }
                    } finally {
                        verifiedDigest.fill(0)
                    }
                } finally {
                    sourceDigest.fill(0)
                }
            } finally {
                verified.close()
            }
            return VerifiedVlt1EncryptedFile(tempOutput)
        } catch (failure: Throwable) {
            tempOutput.delete()
            throw failure
        } finally {
            keyForCleanup?.fill(0)
            metadataPlain.fill(0)
            metadataCipherForCleanup?.fill(0)
        }
    }

    fun decryptToPrivateTemp(
        encryptedSource: File,
        passwordUtf8: ByteArray,
        privateTempDirectory: File
    ): VerifiedVlt1Plaintext {
        require(encryptedSource.isFile && encryptedSource.canRead()) { "Encrypted source is not readable" }
        require(privateTempDirectory.isDirectory && privateTempDirectory.canWrite()) {
            "A private writable temporary directory is required"
        }
        return FileInputStream(encryptedSource).use { input ->
            decryptToPrivateTemp(input, passwordUtf8, privateTempDirectory)
        }
    }

    /**
     * Decrypts from a caller-provided stream into private app storage.
     * The input stream is consumed and closed by this method. The returned plaintext
     * is exposed only after metadata, every record, the final tag, and EOF are verified.
     */
    fun decryptToPrivateTemp(
        encryptedInput: InputStream,
        passwordUtf8: ByteArray,
        privateTempDirectory: File
    ): VerifiedVlt1Plaintext {
        if (!privateTempDirectory.isDirectory || !privateTempDirectory.canWrite()) {
            // The stream ownership contract applies even when the destination is invalid.
            runCatching { encryptedInput.close() }
            throw IllegalArgumentException("A private writable temporary directory is required")
        }
        val tempPlain = File(privateTempDirectory, "vaultix-${UUID.randomUUID()}.tmp")
        var key: ByteArray? = null
        var fixedHeaderForCleanup: ByteArray? = null
        var metadataCipherForCleanup: ByteArray? = null
        try {
            val metadata: Vlt1Metadata
            DataInputStream(BufferedInputStream(encryptedInput)).use { input ->
                    val fixedHeader = ByteArray(Vlt1Header.FIXED_SIZE)
                    fixedHeaderForCleanup = fixedHeader
                    input.readFully(fixedHeader)
                    val header = Vlt1Header.decode(fixedHeader)
                    val metadataLength = input.readInt()
                    require(metadataLength in Vlt1AesGcm.TAG_SIZE_BYTES..Vlt1MetadataCodec.MAX_METADATA_BYTES) {
                        "Invalid VLT1 metadata ciphertext length"
                    }
                    val metadataCipher = ByteArray(metadataLength)
                    metadataCipherForCleanup = metadataCipher
                    input.readFully(metadataCipher)

                    key = keyDeriver.derive(
                        passwordUtf8, header.salt, header.memoryKiB, header.iterations, header.parallelism
                    )
                    val metadataPlain = Vlt1AesGcm.decrypt(
                        key!!,
                        Vlt1AesGcm.metadataNonce(header.noncePrefix),
                        Vlt1AesGcm.metadataAad(fixedHeader, metadataLength),
                        metadataCipher
                    )
                    metadata = try {
                        Vlt1MetadataCodec.decode(metadataPlain)
                    } finally {
                        metadataPlain.fill(0)
                    }

                    StorageCapacityPolicy.requireDirectoryCapacity(
                        privateTempDirectory,
                        metadata.originalSizeBytes,
                        availableSpaceBytes
                    )

                    FileOutputStream(tempPlain).use { fileOut ->
                        BufferedOutputStream(fileOut).use { out ->
                            var expectedIndex = 0L
                            var totalBytes = 0L
                            var previousDataLength: Int? = null
                            while (true) {
                                val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE)
                                try {
                                    input.readFully(recordHeader)
                                    val parsed = parseRecordHeader(recordHeader)
                                    require(parsed.index == expectedIndex) { "Non-sequential VLT1 record index" }
                                    Vlt1RecordIndexPolicy.requireWireRecordIndex(parsed.index)
                                    val nonce = Vlt1AesGcm.payloadNonce(header.noncePrefix, parsed.index)
                                    try {
                                        val aad = Vlt1AesGcm.recordAad(fixedHeader, metadataCipher, recordHeader)
                                        try {
                                            when (parsed.flags) {
                                                FLAG_DATA -> {
                                                    Vlt1RecordIndexPolicy.requireDataIndex(parsed.index)
                                                    require(previousDataLength == null || previousDataLength == header.chunkSize) {
                                                        "Only the final VLT1 data record may be shorter than chunk size"
                                                    }
                                                    require(parsed.length in 1..header.chunkSize) {
                                                        "Invalid VLT1 data record length"
                                                    }
                                                    val cipherText = ByteArray(parsed.length + Vlt1AesGcm.TAG_SIZE_BYTES)
                                                    try {
                                                        input.readFully(cipherText)
                                                        val plain = Vlt1AesGcm.decrypt(key!!, nonce, aad, cipherText)
                                                        try {
                                                            require(plain.size == parsed.length) { "Invalid VLT1 plaintext length" }
                                                            totalBytes = Math.addExact(totalBytes, plain.size.toLong())
                                                            require(totalBytes <= metadata.originalSizeBytes) {
                                                                "VLT1 payload exceeds declared size"
                                                            }
                                                            out.write(plain)
                                                        } finally {
                                                            plain.fill(0)
                                                        }
                                                    } finally {
                                                        cipherText.fill(0)
                                                    }
                                                    previousDataLength = parsed.length
                                                    expectedIndex++
                                                }
                                                FLAG_FINAL -> {
                                                    Vlt1RecordIndexPolicy.requireFinalIndex(parsed.index)
                                                    require(parsed.length == 0) { "Invalid VLT1 final record length" }
                                                    val finalTag = ByteArray(Vlt1AesGcm.TAG_SIZE_BYTES)
                                                    try {
                                                        input.readFully(finalTag)
                                                        val finalPlain = Vlt1AesGcm.decrypt(key!!, nonce, aad, finalTag)
                                                        try {
                                                            require(finalPlain.isEmpty()) { "Invalid VLT1 final record" }
                                                            require(totalBytes == metadata.originalSizeBytes) {
                                                                "VLT1 file size mismatch"
                                                            }
                                                        } finally {
                                                            finalPlain.fill(0)
                                                        }
                                                    } finally {
                                                        finalTag.fill(0)
                                                    }
                                                    require(input.read() == -1) { "Trailing bytes after VLT1 final record" }
                                                    out.flush()
                                                    fileOut.fd.sync()
                                                    return VerifiedVlt1Plaintext(tempPlain, metadata)
                                                }
                                                else -> throw IllegalArgumentException("Unknown VLT1 record flags")
                                            }
                                        } finally {
                                            aad.fill(0)
                                        }
                                    } finally {
                                        nonce.fill(0)
                                    }
                                } finally {
                                    recordHeader.fill(0)
                                }
                            }
                        }
                    }
            }
            throw EOFException("Missing VLT1 final record")
        } catch (failure: Throwable) {
            tempPlain.delete()
            throw failure
        } finally {
            key?.fill(0)
            fixedHeaderForCleanup?.fill(0)
            metadataCipherForCleanup?.fill(0)
        }
    }

    private fun newHeader(): Vlt1Header {
        val salt = ByteArray(Vlt1Header.SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(Vlt1Header.NONCE_PREFIX_SIZE).also(random::nextBytes)
        val fileId = ByteArray(Vlt1Header.FILE_ID_SIZE).also(random::nextBytes)
        return Vlt1Header(
            Vlt1Header.DEFAULT_MEMORY_KIB,
            Vlt1Header.DEFAULT_ITERATIONS,
            Vlt1Header.DEFAULT_PARALLELISM,
            Vlt1Header.DEFAULT_CHUNK_SIZE,
            salt, nonce, fileId
        )
    }

    private fun readChunk(input: InputStream, buffer: ByteArray): Int {
        var count = 0
        while (count < buffer.size) {
            val read = input.read(buffer, count, buffer.size - count)
            if (read < 0) break
            if (read == 0) {
                val single = input.read()
                if (single < 0) break
                buffer[count++] = single.toByte()
            } else {
                count += read
            }
        }
        return count
    }

    private fun recordHeader(index: Long, length: Int, flags: Int): ByteArray =
        ByteBuffer.allocate(Vlt1AesGcm.RECORD_HEADER_SIZE)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(index.toInt())
            .putInt(length)
            .put(flags.toByte())
            .array()

    private data class ParsedRecord(val index: Long, val length: Int, val flags: Int)

    private fun parseRecordHeader(bytes: ByteArray): ParsedRecord {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val index = buffer.int.toLong() and 0xFFFF_FFFFL
        val lengthLong = buffer.int.toLong() and 0xFFFF_FFFFL
        require(lengthLong <= Int.MAX_VALUE) { "VLT1 record length overflow" }
        return ParsedRecord(index, lengthLong.toInt(), buffer.get().toInt() and 0xFF)
    }

    private fun writeInt(out: OutputStream, value: Int) {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array())
    }

    companion object {
        private const val FLAG_DATA = 0
        private const val FLAG_FINAL = 1
    }
}


/**
 * Atomically publishes a fully written file without replacing an existing destination.
 *
 * A hard link adds the destination directory entry in one filesystem operation. Unlike
 * renameTo()/ATOMIC_MOVE, link creation has create-new semantics: if the destination
 * already exists, publication fails and the existing file is left untouched.
 *
 * The temporary file must be on the same filesystem as the destination. Providers and
 * filesystems that do not support hard links fail closed; callers must not fall back to
 * a non-atomic rename or copy. SAF/MediaStore destinations need their own provider-
 * specific transactional publisher rather than this File-based implementation.
 */
internal object AtomicOutputPublisher {
    fun publishNoReplace(verifiedTemp: File, destination: File): File {
        require(verifiedTemp.isFile) { "Verified temporary output is missing" }

        val tempParent = verifiedTemp.absoluteFile.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Temporary output parent is required")
        val destinationParent = destination.absoluteFile.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Destination parent is required")
        require(tempParent == destinationParent) {
            "Temporary output and destination must share the same directory"
        }
        require(verifiedTemp.canonicalFile != destination.canonicalFile) {
            "Temporary output and destination must differ"
        }

        // Files.createLink is atomic and fails with FileAlreadyExistsException if
        // another writer wins the destination-name race. Never replace that file.
        java.nio.file.Files.createLink(destination.toPath(), verifiedTemp.toPath())

        // Publication has succeeded: destination now references the complete verified
        // inode. Removing the temporary name is cleanup only; a cleanup failure must
        // not turn a successfully published output into a reported encryption failure.
        runCatching { java.nio.file.Files.deleteIfExists(verifiedTemp.toPath()) }
        return destination
    }
}
