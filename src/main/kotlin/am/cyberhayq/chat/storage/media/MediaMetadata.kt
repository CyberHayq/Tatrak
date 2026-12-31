package am.cyberhayq.chat.storage.media

import androidx.exifinterface.media.ExifInterface
import com.google.common.io.ByteStreams
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Copies a photo or video that is sent as it is, without what it tells besides the picture: place, phone, times,
 * texts, previews and hidden videos. Nothing is encoded again. JPEG and PNG lose those parts; in WebP, HEIC / AVIF,
 * MP4 / MOV / 3GP and WebM they are overwritten where they stand, so no part of the picture moves. The type comes
 * from the content; every other file, music in an MP4 or WebM too, is copied byte for byte.
 */
object MediaMetadata {
    /** Opened a second time for the formats whose parts are found first and overwritten during the copy. */
    fun interface Source {
        @Throws(IOException::class) fun open(): InputStream
    }

    /** A photo or video whose parts cannot be told apart, so that nobody knows what it would tell. */
    class DamagedMediaException(cause: Exception?) : IOException("damaged media", cause)

    private class Patch(val at: Long, val length: Long, val bytes: ByteArray? = null)

    private const val HEAD = 12
    private const val MAX_HEADER = 64L shl 20
    private val PNG = "\u0089PNG\r\n\u001A\n".latin()
    private val PNG_KEPT =
        setOf("tRNS", "cHRM", "gAMA", "iCCP", "sBIT", "sRGB", "cICP", "mDCV", "cLLI", "bKGD", "hIST", "pHYs", "sPLT", "acTL", "fcTL", "fdAT")
    private val WEBP_KEPT = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF", "ICCP")
    private val BOXES_KEPT = setOf("ftyp", "styp", "mdat", "moof", "mfra", "sidx", "ssix", "pdin", "free", "skip", "wide")
    private val TRACKS_KEPT = setOf("vide", "soun", "pict", "auxv")

    @JvmStatic
    @Throws(IOException::class)
    fun copy(source: Source, target: OutputStream) {
        val out = target.buffered()
        try {
            val found =
                PushbackInputStream(source.open(), HEAD).use { input ->
                    val head = ByteArray(HEAD).let { it.copyOf(ByteStreams.read(input, it, 0, HEAD)) }
                    input.unread(head)
                    val start = head.latin()
                    when {
                        start.startsWith("\u001A\u0045\u00DF\u00A3") -> webm(Reader(input))
                        isBoxed(start) -> boxes(Reader(input))
                        else -> {
                            when {
                                start.startsWith("\u00FF\u00D8\u00FF") -> jpeg(Reader(input), out)
                                head.size >= PNG.size && head.copyOf(PNG.size).contentEquals(PNG) -> png(Reader(input), out)
                                start.startsWith("RIFF") && start.endsWith("WEBP") -> webp(Reader(input), out)
                                else -> input.copyTo(out)
                            }
                            null
                        }
                    }
                }
            if (found != null) patched(source, out, found) // after the first stream is closed: some apps give one at a time
            out.flush()
        } catch (e: EOFException) {
            throw DamagedMediaException(e)
        } catch (e: IndexOutOfBoundsException) {
            throw DamagedMediaException(e)
        } catch (e: BufferUnderflowException) {
            throw DamagedMediaException(e)
        }
    }

    /** MP4 and its relatives; old QuickTime files have no `ftyp`. An `M4A ` file is music by its name. */
    private fun isBoxed(start: String) =
        when (start.drop(4).take(4)) {
            "ftyp" -> start.drop(8) !in setOf("M4A ", "M4B ", "M4P ")
            "moov", "mdat", "wide" -> true
            else -> false
        } && !start.all { it in ' '..'~' || it in "\t\r\n" } // not a text with this word: a box has a binary length

    private fun damaged(): Nothing = throw DamagedMediaException(null)

    private fun String.latin() = toByteArray(Charsets.ISO_8859_1)
    private fun ByteArray.latin() = String(this, Charsets.ISO_8859_1)
    private fun ByteArray.startsWith(text: String) = size >= text.length && copyOf(text.length).latin() == text
    private fun int(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()

    // --- the turn of the picture, the one part of EXIF that is needed to show it

    private fun orientation(exif: ByteArray): Int =
        try {
            ExifInterface(exif.inputStream(), ExifInterface.STREAM_TYPE_EXIF_DATA_ONLY)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                .takeIf { it in ExifInterface.ORIENTATION_NORMAL..ExifInterface.ORIENTATION_ROTATE_270 }
        } catch (e: Exception) {
            null
        } ?: ExifInterface.ORIENTATION_NORMAL

    /** A TIFF block with the orientation (tag 0x0112, one SHORT) and nothing else. */
    private fun turn(orientation: Int): ByteArray =
        ByteBuffer.allocate(26).put("MM\u0000*".latin()).putInt(8).putShort(1)
            .putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).array()

    // --- JPEG

    private fun jpeg(input: Reader, out: OutputStream) {
        input.exactly(2)
        out.write(byteArrayOf(-1, 0xD8.toByte()))
        var marker = -1
        while (true) {
            if (marker < 0) {
                while (input.byte() != 0xFF) Unit // stray bytes between the parts are left out, as decoders do
                do marker = input.byte() while (marker == 0xFF)
            }
            if (marker == 0xD9) { // the end; what follows is another picture or video
                out.write(byteArrayOf(-1, marker.toByte()))
                return
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                out.write(byteArrayOf(-1, marker.toByte()))
                marker = -1
                continue
            }
            val length = input.byte() shl 8 or input.byte()
            if (length < 2) damaged()
            val payload = input.exactly(length - 2)
            if (marker == 0xE2 && hasViews(payload)) damaged()
            if (keeps(marker, payload)) {
                segment(out, marker, payload)
            } else if (marker == 0xE1 && payload.startsWith("Exif\u0000\u0000")) {
                val orientation = orientation(payload)
                if (orientation != ExifInterface.ORIENTATION_NORMAL) segment(out, marker, "Exif\u0000\u0000".latin() + turn(orientation))
            }
            // a picture that breaks off here can still be shown, and all that told something is behind
            marker = if (marker == 0xDA) input.copyToMarker(out).also { if (it < 0) return } else -1
        }
    }

    /** Whether a multi-picture file (CIPA DC-007) holds several views, not only previews or a gain map: they would be lost. */
    private fun hasViews(payload: ByteArray): Boolean {
        if (!payload.startsWith("MPF\u0000")) return false
        return try {
            val list = ByteBuffer.wrap(payload, 4, payload.size - 4).slice()
            if (payload[4] == 'I'.code.toByte()) list.order(ByteOrder.LITTLE_ENDIAN)
            val tags = list.getInt(4)
            val entries = (0 until list.getShort(tags)).map { tags + 2 + 12 * it }.find { list.getShort(it) == 0xB002.toShort() } ?: return false
            val from = list.getInt(entries + 8)
            (0 until list.getInt(entries + 4) / 16).any { list.getInt(from + 16 * it) and 0xFF0000 == 0x020000 }
        } catch (e: IndexOutOfBoundsException) {
            false
        }
    }

    private fun keeps(marker: Int, payload: ByteArray) =
        when (marker) {
            0xE0 -> payload.startsWith("JFIF\u0000") && payload.size == 14 // no preview
            0xE2 -> payload.startsWith("ICC_PROFILE\u0000")
            0xEE -> payload.startsWith("Adobe")
            else -> marker !in 0xE0..0xEF && marker != 0xFE
        }

    private fun segment(out: OutputStream, marker: Int, payload: ByteArray) {
        val length = payload.size + 2
        out.write(byteArrayOf(-1, marker.toByte(), (length shr 8).toByte(), length.toByte()))
        out.write(payload)
    }

    // --- PNG

    private fun png(input: Reader, out: OutputStream) {
        out.write(input.exactly(PNG.size))
        do {
            val length = input.int()
            val name = input.exactly(4)
            val type = name.latin()
            if (length < 0) damaged()
            if (type[0].isUpperCase() || type in PNG_KEPT) {
                out.write(int(length) + name)
                input.copy(length + 4L, out)
            } else if (type == "eXIf" && length <= MAX_HEADER) {
                val orientation = orientation("Exif\u0000\u0000".latin() + input.exactly(length))
                input.skip(4)
                if (orientation != ExifInterface.ORIENTATION_NORMAL) {
                    val chunk = name + turn(orientation)
                    out.write(int(chunk.size - 4) + chunk + int(CRC32().apply { update(chunk) }.value.toInt()))
                }
            } else {
                input.skip(length + 4L)
            }
        } while (type != "IEND")
    }

    // --- WebP

    private fun webp(input: Reader, out: OutputStream) {
        val header = input.exactly(HEAD)
        out.write(header)
        var left = (Integer.reverseBytes(ByteBuffer.wrap(header).getInt(4)).toLong() and 0xFFFFFFFFL) - 4
        while (left >= 8) {
            val name = input.exactly(4)
            val size = input.exactly(4)
            val length = Integer.reverseBytes(ByteBuffer.wrap(size).getInt()).toLong() and 0xFFFFFFFFL
            val padded = length + (length and 1)
            out.write(name + size)
            when {
                name.latin() in WEBP_KEPT -> input.copy(padded, out)
                length > MAX_HEADER -> damaged()
                else -> {
                    val payload = input.exactly(padded.toInt())
                    val empty = ByteArray(payload.size)
                    if (name.latin() == "EXIF" && length >= 26) {
                        val exif = if (payload.startsWith("Exif\u0000\u0000")) payload else "Exif\u0000\u0000".latin() + payload
                        turn(orientation(exif)).copyInto(empty)
                    } else if (name.latin() == "XMP ") {
                        empty.fill(' '.code.toByte())
                    }
                    out.write(empty)
                }
            }
            left -= 8 + padded
        }
    }

    // --- HEIC, AVIF, MP4, MOV, 3GP

    /** A box of [data]: its type is at [at] + 4, its content from [body] to [end]. */
    private class Box(val type: String, val at: Int, val body: Int, val end: Int)

    private class Boxes(val data: ByteArray, val offset: Long) {
        val patches = ArrayList<Patch>()
        val buffer: ByteBuffer = ByteBuffer.wrap(data)

        fun children(from: Int, to: Int): List<Box> {
            val found = ArrayList<Box>()
            var at = from
            while (to - at >= 8) {
                val size = buffer.getInt(at).toLong() and 0xFFFFFFFFL
                val body = if (size == 1L) at + 16 else at + 8
                val length = if (size == 1L) buffer.getLong(at + 8) else if (size == 0L) (to - at).toLong() else size
                if (length < body - at || length > to - at) damaged()
                found += Box(String(data, at + 4, 4, Charsets.ISO_8859_1), at, body, at + length.toInt())
                at += length.toInt()
            }
            return found
        }

        fun children(box: Box) = children(box.body, box.end)

        fun erase(from: Int, to: Int) {
            if (to > from) patches += Patch(offset + from, (to - from).toLong())
        }

        fun erase(box: Box) {
            patches += Patch(offset + box.at + 4, 4, "free".latin())
            erase(box.body, box.end)
        }

        /** The made and changed times at the start of `mvhd`, `tkhd` and `mdhd`. */
        fun undate(box: Box) = erase(box.body + 4, box.body + if (data[box.body].toInt() == 0) 12 else 20)
    }

    private fun boxes(input: Reader): List<Patch> {
        val patches = ArrayList<Patch>()
        var picture = false
        var movie = false
        var fragments = false
        var samples = false
        var erasedTrack = false
        while (true) {
            val at = input.position
            val head = input.upTo(8)
            if (head.size < 8) {
                if (head.isNotEmpty()) patches += Patch(at, head.size.toLong())
                break
            }
            val type = head.copyOfRange(4, 8).latin()
            var size = ByteBuffer.wrap(head).getInt().toLong() and 0xFFFFFFFFL
            if (size == 1L) size = ByteBuffer.wrap(input.exactly(8)).getLong()
            val body = input.position
            if (size != 0L && size < body - at && !movie && !picture) damaged()
            // to the end of the file; so are bytes of a phone's own behind the last box, whatever length they claim
            val toEnd = size < body - at || size >= Long.MAX_VALUE - at
            if (toEnd) size = Long.MAX_VALUE - at
            fragments = fragments || type == "moof"
            samples = samples || type == "mdat"
            if (type == "moov" || type == "meta") {
                val content = if (toEnd) input.upTo(MAX_HEADER.toInt()) else if (size - (body - at) > MAX_HEADER) damaged() else input.exactly((size - (body - at)).toInt())
                val boxes = Boxes(content, body)
                if (type == "moov") {
                    movie = true
                    val (hasPicture, hasErased) = movie(boxes)
                    picture = picture || hasPicture
                    erasedTrack = erasedTrack || hasErased
                    patches += boxes.patches
                } else if (still(boxes)) {
                    picture = true
                    patches += boxes.patches
                } else {
                    patches += Patch(at + 4, 4, "free".latin())
                    patches += Patch(body, content.size.toLong())
                }
            } else {
                if (type !in BOXES_KEPT) {
                    patches += Patch(at + 4, 4, "free".latin())
                    patches += Patch(body, size - (body - at))
                }
                val ownTail = type !in BOXES_KEPT && (movie || picture)
                if (toEnd || !input.skipped(size - (body - at))) {
                    if (toEnd || ownTail) break
                    damaged()
                }
            }
        }
        if (samples && !movie && !picture) damaged() // broken off before the list of its tracks
        if (!picture) return emptyList() // music, or nothing that is known
        if (fragments && erasedTrack) damaged() // the parts of a track in fragments are not looked up
        return patches
    }

    /** Whether the movie has a picture, and whether a track was erased. */
    private fun movie(boxes: Boxes): Pair<Boolean, Boolean> {
        var picture = false
        var erased = false
        for (box in boxes.children(0, boxes.data.size)) {
            when (box.type) {
                "mvhd" -> boxes.undate(box)
                "udta", "meta", "uuid" -> boxes.erase(box)
                "trak" -> {
                    val parts = boxes.children(box)
                    val media = parts.find { it.type == "mdia" }?.let(boxes::children) ?: damaged()
                    val handler = media.find { it.type == "hdlr" }?.let { String(boxes.data, it.body + 8, 4, Charsets.ISO_8859_1) }
                    if (handler in TRACKS_KEPT) {
                        picture = picture || handler == "vide" || handler == "pict"
                        parts.filter { it.type == "tkhd" }.forEach(boxes::undate)
                        parts.filter { it.type in setOf("udta", "meta", "uuid") }.forEach(boxes::erase)
                        media.filter { it.type == "mdhd" }.forEach(boxes::undate)
                    } else {
                        erased = true
                        val table = media.find { it.type == "minf" }?.let(boxes::children)?.find { it.type == "stbl" }?.let(boxes::children) ?: damaged()
                        samples(boxes, table)
                        boxes.erase(box)
                    }
                }
            }
        }
        return picture to erased
    }

    /** Erases what a track of places, sensors or texts has in the file, chunk by chunk. */
    private fun samples(boxes: Boxes, table: List<Box>) {
        val data = boxes.buffer
        fun find(type: String) = table.find { it.type == type }?.body
        val wide = find("co64")
        val chunks = wide ?: find("stco") ?: damaged()
        val runs = find("stsc") ?: damaged()
        val sizes = find("stsz") ?: damaged()
        val sameSize = data.getInt(sizes + 4)
        val samples = data.getInt(sizes + 8)
        val runCount = data.getInt(runs + 4)
        var run = 0
        var sample = 0
        for (chunk in 0 until data.getInt(chunks + 4)) {
            while (run + 1 < runCount && data.getInt(runs + 8 + 12 * (run + 1)) <= chunk + 1) run++
            if (run >= runCount) damaged()
            var length = 0L
            repeat(minOf(data.getInt(runs + 8 + 12 * run + 4), samples - sample)) {
                length += if (sameSize != 0) sameSize else data.getInt(sizes + 12 + 4 * sample)
                sample++
            }
            val at = if (wide != null) data.getLong(chunks + 8 + 8 * chunk) else data.getInt(chunks + 8 + 4 * chunk).toLong() and 0xFFFFFFFFL
            if (at < 0 || length < 0) damaged()
            boxes.patches += Patch(at, length)
        }
    }

    /** The parts list of a HEIC or AVIF; false when it is not one. Its picture has its turn in its own properties. */
    private fun still(boxes: Boxes): Boolean {
        val data = boxes.buffer
        val parts = boxes.children(4, boxes.data.size)
        if (parts.find { it.type == "hdlr" }?.let { String(boxes.data, it.body + 8, 4, Charsets.ISO_8859_1) } != "pict") return false
        val erased = HashSet<Int>()
        val names = parts.find { it.type == "iinf" } ?: damaged()
        for (entry in boxes.children(names.body + if (boxes.data[names.body].toInt() == 0) 6 else 8, names.end)) {
            val version = boxes.data[entry.body].toInt()
            if (entry.type != "infe" || version < 2) continue
            val id = if (version == 2) data.getShort(entry.body + 4).toInt() and 0xFFFF else data.getInt(entry.body + 4)
            val type = entry.body + if (version == 2) 8 else 10
            if (String(boxes.data, type, 4, Charsets.ISO_8859_1) in setOf("Exif", "mime", "uri ")) {
                erased += id
                boxes.patches += Patch(boxes.offset + type, 4, "free".latin())
            }
        }
        parts.filter { it.type in setOf("xml ", "bxml", "udta", "uuid") }.forEach(boxes::erase)
        if (erased.isNotEmpty()) places(boxes, parts, erased)
        return true
    }

    private fun places(boxes: Boxes, parts: List<Box>, erased: Set<Int>) {
        val data = boxes.data
        val box = parts.find { it.type == "iloc" } ?: damaged()
        val inner = parts.find { it.type == "idat" }
        val version = data[box.body].toInt()
        var at = box.body + 4
        fun number(bytes: Int): Long {
            var value = 0L
            repeat(bytes) { value = value shl 8 or (data[at++].toLong() and 0xFF) }
            return value
        }
        val widths = number(2).toInt()
        val offsetWidth = widths shr 12
        val lengthWidth = widths shr 8 and 15
        val baseWidth = widths shr 4 and 15
        val indexWidth = if (version == 0) 0 else widths and 15
        repeat(number(if (version < 2) 2 else 4).toInt()) {
            val id = number(if (version < 2) 2 else 4).toInt()
            val method = if (version == 0) 0 else number(2).toInt() and 15
            val elsewhere = number(2) != 0L
            val base = number(baseWidth)
            repeat(number(2).toInt()) {
                number(indexWidth)
                val from = base + number(offsetWidth)
                val length = number(lengthWidth)
                if (id in erased) {
                    if (elsewhere || length == 0L || from < 0 || length < 0) damaged()
                    boxes.patches +=
                        when (method) {
                            0 -> Patch(from, length)
                            1 -> Patch(boxes.offset + (inner ?: damaged()).body + from, length)
                            else -> damaged()
                        }
                }
            }
        }
    }

    // --- WebM

    /** All elements in one row: only what is entered is looked into, and their names do not repeat between levels. */
    private fun webm(input: Reader): List<Patch> {
        val patches = ArrayList<Patch>()
        while (true) {
            val at = input.position
            val (id, size) = element(input) ?: break
            val body = input.position
            when (id) {
                0x18538067L, 0x1549A966L -> continue // Segment, Info
                0x1F43B675L -> if (size < 0) continue // a Cluster written live
                0x1654AE6BL -> { // Tracks
                    if (size !in 0..MAX_HEADER) damaged()
                    if (isMusic(input.exactly(size.toInt()))) return emptyList()
                    continue
                }
                0x4D80L, 0x5741L -> patches += Patch(body, size) // the app's name must be there, but may be empty
                // Tags, Attachments, DateUTC, Title, file names, and the checksums that no longer fit
                0x1254C367L, 0x1941A469L, 0x4461L, 0x7BA9L, 0x7384L, 0x3C83ABL, 0x3E83BBL, 0xBFL -> {
                    if (size < 0) damaged()
                    // the element becomes a Void of the same length
                    val width = minOf(8, (body - at - 1).toInt())
                    val rest = body + size - at - 1 - width
                    val length = ByteBuffer.allocate(8).putLong(rest or (1L shl 7 * width)).array().copyOfRange(8 - width, 8)
                    patches += Patch(at, 1L + width, byteArrayOf(0xEC.toByte()) + length)
                    patches += Patch(at + 1 + width, rest)
                }
            }
            if (size < 0) damaged()
            if (!input.skipped(size)) damaged()
        }
        return patches
    }

    /** The name and the size (-1: unknown) of the next element; null at the end. */
    private fun element(input: Reader): Pair<Long, Long>? {
        val first = input.upTo(1).firstOrNull()?.toInt()?.and(0xFF) ?: return null
        val idWidth = Integer.numberOfLeadingZeros(first) - 23
        if (idWidth > 4) damaged()
        var id = first.toLong()
        repeat(idWidth - 1) { id = id shl 8 or input.byte().toLong() }
        val start = input.byte()
        val width = Integer.numberOfLeadingZeros(start) - 23
        if (width > 8) damaged()
        var size = (start and (0xFF shr width)).toLong()
        repeat(width - 1) { size = size shl 8 or input.byte().toLong() }
        return id to if (size == (1L shl 7 * width) - 1) -1 else size
    }

    /** Whether all tracks have sound only (TrackEntry, TrackType 2). */
    private fun isMusic(tracks: ByteArray): Boolean {
        val types = ArrayList<Int>()
        try {
            val input = Reader(tracks.inputStream())
            while (true) {
                val (id, size) = element(input) ?: break
                if (id == 0xAEL) continue
                val value = input.exactly(size.toInt())
                if (id == 0x83L) types += value.last().toInt()
            }
        } catch (e: Exception) {
            return false
        }
        return types.isNotEmpty() && types.all { it == 2 }
    }

    // --- the copy with the found parts overwritten

    private fun patched(source: Source, out: OutputStream, found: List<Patch>) {
        val patches = found.sortedBy { it.at }
        source.open().use { input ->
            val buffer = ByteArray(64 * 1024)
            var position = 0L
            var first = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                while (first < patches.size && patches[first].run { at + length } <= position) first++
                var next = first
                while (next < patches.size && patches[next].at < position + count) {
                    val patch = patches[next++]
                    val from = maxOf(patch.at, position)
                    val to = minOf(patch.at + patch.length, position + count)
                    if (patch.bytes == null) {
                        if (to > from) buffer.fill(0, (from - position).toInt(), (to - position).toInt())
                    } else {
                        for (i in from until to) buffer[(i - position).toInt()] = patch.bytes[(i - patch.at).toInt()]
                    }
                }
                out.write(buffer, 0, count)
                position += count
            }
        }
    }

    /** A buffered stream that knows its position and ends with an [EOFException]. */
    private class Reader(private val input: InputStream) {
        private val buffer = ByteArray(64 * 1024)
        private var next = 0
        private var limit = 0
        var position = 0L
            private set

        private fun fill(): Boolean {
            if (next < limit) return true
            next = 0
            limit = maxOf(0, input.read(buffer))
            return limit > 0
        }

        fun byte(): Int {
            if (!fill()) throw EOFException()
            position++
            return buffer[next++].toInt() and 0xFF
        }

        fun int() = byte() shl 24 or (byte() shl 16) or (byte() shl 8) or byte()

        /** Fewer bytes only at the end of the stream. */
        fun upTo(count: Int): ByteArray {
            val bytes = java.io.ByteArrayOutputStream(minOf(count, buffer.size)) // a false length must not take the memory
            move(count.toLong()) { from, length -> bytes.write(buffer, from, length) }
            return bytes.toByteArray()
        }

        fun exactly(count: Int) = upTo(count).also { if (it.size != count) throw EOFException() }

        fun copy(count: Long, out: OutputStream) {
            if (!move(count) { from, length -> out.write(buffer, from, length) }) throw EOFException()
        }

        fun skip(count: Long) {
            if (!skipped(count)) throw EOFException()
        }

        /** False when the stream ends before; a file's own skip may go past its end, so the last byte is read. */
        fun skipped(count: Long): Boolean {
            var left = count
            while (left > limit - next + 1) {
                left -= limit - next
                position += limit - next
                next = limit
                val jumped = input.skip(left - 1)
                if (jumped <= 0) break
                left -= jumped
                position += jumped
            }
            return move(left) { _, _ -> }
        }

        private inline fun move(count: Long, part: (Int, Int) -> Unit): Boolean {
            var left = count
            while (left > 0) {
                if (!fill()) return false
                val length = minOf(left, (limit - next).toLong()).toInt()
                part(next, length)
                next += length
                position += length
                left -= length
            }
            return true
        }

        /** Copies the compressed picture of a JPEG up to the next marker, which it returns; -1 at the end. */
        fun copyToMarker(out: OutputStream): Int {
            while (fill()) {
                val start = next
                while (next < limit && buffer[next] != (-1).toByte()) next++
                out.write(buffer, start, next - start)
                position += next - start
                if (next == limit) continue
                var value: Int
                do {
                    if (!fill()) return -1
                    value = byte()
                } while (value == 0xFF)
                if (value != 0 && value !in 0xD0..0xD7) return value
                out.write(byteArrayOf(-1, value.toByte()))
            }
            return -1
        }
    }
}
