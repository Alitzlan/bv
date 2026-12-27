package dev.aaa1115910.biliapi.entity.danmaku

import io.ktor.util.decodeBase64String
import okio.ByteString.Companion.readByteString
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import java.io.BufferedInputStream
import java.util.zip.GZIPInputStream

class DanmakuMaskSegment(
    val range: LongRange,
    private val decode: () -> List<DanmakuMaskFrame>
) {
    // Only the UI's active segment owns decoded frames. Never memoize the whole timeline.
    val frames: List<DanmakuMaskFrame> get() = decode()
}

sealed class DanmakuMaskFrame(
    open val range: LongRange
)

data class DanmakuWebMaskFrame(
    override val range: LongRange,
    val svg: String
) : DanmakuMaskFrame(range)

data class DanmakuMobMaskFrame(
    override val range: LongRange,
    val width: Int,
    val height: Int,
    val image: ByteArray
) : DanmakuMaskFrame(range) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as DanmakuMobMaskFrame

        if (range != other.range) return false
        if (width != other.width) return false
        if (height != other.height) return false
        if (!image.contentEquals(other.image)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = range.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + image.contentHashCode()
        return result
    }
}

data class DanmakuMask(
    val type: DanmakuMaskType,
    val segments: List<DanmakuMaskSegment>
) {
    companion object {
        fun fromBinary(binary: ByteArray, type: DanmakuMaskType): DanmakuMask =
            index(DataInputStream(binary.inputStream()), binary.size.toLong(), type) { start, size ->
                ByteArrayInputStream(binary, start.toInt(), size)
            }

        fun fromFile(file: File, type: DanmakuMaskType): DanmakuMask =
            DataInputStream(file.inputStream().buffered()).use { input ->
                index(input, file.length(), type) { start, size ->
                    val data = ByteArray(size)
                    RandomAccessFile(file, "r").use {
                        it.seek(start)
                        it.readFully(data)
                    }
                    data.inputStream()
                }
            }

        private fun index(
            input: DataInputStream,
            length: Long,
            type: DanmakuMaskType,
            read: (Long, Int) -> ByteArrayInputStream
        ): DanmakuMask {
            require(input.readInt() == 0x4D41534B) { "Not a mask file" }
            input.readInt() // version
            input.readInt() // flags
            val count = input.readInt()
            require(count in 0..16_384 && 16L + 16L * count <= length)
            val times = LongArray(count)
            val offsets = LongArray(count + 1)
            repeat(count) { i ->
                times[i] = input.readLong()
                offsets[i] = input.readLong()
                require(times[i] >= 0 && (i == 0 || times[i] > times[i - 1]))
                require(offsets[i] in (16L + 16L * count) until length)
            }
            offsets[count] = length
            return DanmakuMask(type, List(count) { i ->
                val start = offsets[i]
                val size = offsets[i + 1] - start
                require(size in 1L..2L * 1024 * 1024)
                val end = times.getOrNull(i + 1) ?: Long.MAX_VALUE
                val range = (if (i == 0) 0L else times[i]) until end
                DanmakuMaskSegment(range) {
                    val compressed = read(start, size.toInt())
                    DataInputStream(BufferedInputStream(GZIPInputStream(compressed))).use {
                        decodeFrames(it, type, range)
                    }
                }
            })
        }

        private fun decodeFrames(
            stream: DataInputStream,
            type: DanmakuMaskType,
            range: LongRange
        ): List<DanmakuMaskFrame> {
            val frames = mutableListOf<DanmakuMaskFrame>()
            var remaining = 5 * 1024 * 1024
            while (true) {
                // Peek for EOF instead of using available() on a gzip stream.
                stream.mark(1)
                if (stream.read() == -1) break
                stream.reset()
                require(frames.size < 1_024)
                val header = stream.readInt()
                val time = stream.readLong()
                val start = if (frames.isEmpty()) range.first else time
                val frame = when (type) {
                    DanmakuMaskType.WebMask -> {
                        require(header in 1..minOf(remaining, 256 * 1024))
                        remaining -= header
                        val encoded = stream.readByteString(header).utf8()
                        DanmakuWebMaskFrame(start..range.last,
                            encoded.substringAfter(',').replace("\n", "").decodeBase64String())
                    }
                    DanmakuMaskType.MobMask -> {
                        val width = header ushr 16
                        val height = header and 0xffff
                        require(width == 320 && height == 180 && remaining >= 7200)
                        remaining -= 7200
                        val data = ByteArray(7200)
                        stream.readFully(data)
                        DanmakuMobMaskFrame(start..range.last, width, height, data)
                    }
                }
                frames.add(frame)
            }
            return frames.mapIndexed { i, frame ->
                val end = frames.getOrNull(i + 1)?.range?.first ?: (range.last + 1)
                val interval = frame.range.first until end
                when (frame) {
                    is DanmakuWebMaskFrame -> frame.copy(range = interval)
                    is DanmakuMobMaskFrame -> frame.copy(range = interval)
                }
            }
        }
    }
}

enum class DanmakuMaskType {
    WebMask, MobMask
}