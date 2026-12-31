package am.cyberhayq.chat.storage.media

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Photos and videos made here, each telling a place, a phone and a time; every such text holds [SECRET]. */
internal object SampleMedia {
    const val SECRET = "SECRET"
    const val PLACE = "$SECRET+40.1800+044.5100/"
    private const val TIME = 0x5E0BE100 // any time that is not zero

    fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    fun int(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()
    private fun short(value: Int) = bytes(value shr 8, value)
    private fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)
    private fun join(vararg parts: ByteArray) = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()

    private fun picture() =
        Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until width) for (y in 0 until height) setPixel(x, y, Color.rgb(x * 4, y * 5, 90))
        }

    // --- JPEG

    val icc = join(ascii("ICC_PROFILE\u0000"), bytes(1, 1), ByteArray(40) { 7 })

    fun jpeg(orientation: Int = ExifInterface.ORIENTATION_ROTATE_90): ByteArray {
        val file = File.createTempFile("sample", ".jpg")
        try {
            file.outputStream().use { picture().compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation")
                setAttribute(ExifInterface.TAG_MODEL, "$SECRET phone")
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:31 10:00:00")
                setLatLong(40.18, 44.51)
            }.saveAttributes()
            val plain = file.readBytes()
            return join(
                plain.copyOf(2),
                segment(0xFE, ascii("$SECRET comment")),
                segment(0xE1, ascii("http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta>$SECRET</x:xmpmeta>")),
                segment(0xE2, icc),
                segment(0xED, ascii("Photoshop 3.0\u0000$SECRET city")),
                plain.copyOfRange(2, plain.size),
            )
        } finally {
            file.delete()
        }
    }

    /** A motion photo: a video with its own place after the end of the picture. */
    fun motionPhoto() = join(jpeg(), mp4())

    /** Two pictures in one file, as [type] of the second says (CIPA DC-007): 0x020002 is a stereo pair, 0 a phone's HDR gain map. */
    fun twoPictures(type: Int): ByteArray {
        fun entry(kind: Int) = join(int(kind), int(100), int(0), int(0))
        val list = join(ascii("MPF\u0000MM\u0000*"), int(8), short(1), short(0xB002), short(7), int(32), int(26), int(0), entry(0x030000), entry(type))
        val first = jpeg()
        return join(first.copyOf(2), segment(0xE2, list), first.copyOfRange(2, first.size), jpeg())
    }

    private fun segment(marker: Int, payload: ByteArray) = join(bytes(0xFF, marker), short(payload.size + 2), payload)

    /** The TIFF block of [jpeg]'s EXIF. */
    private fun tiff(): ByteArray {
        val jpeg = jpeg()
        val start = String(jpeg, Charsets.ISO_8859_1).indexOf("Exif\u0000\u0000")
        val length = (jpeg[start - 2].toInt() and 0xFF shl 8) or (jpeg[start - 1].toInt() and 0xFF)
        return jpeg.copyOfRange(start + 6, start - 2 + length)
    }

    // --- PNG and WebP

    fun png(): ByteArray {
        val plain = ByteArrayOutputStream().also { picture().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val afterHeader = 8 + 25
        return join(
            plain.copyOf(afterHeader),
            chunk("tEXt", ascii("Comment\u0000$SECRET")),
            chunk("iTXt", ascii("XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000$SECRET")),
            chunk("tIME", bytes(7, 234, 12, 31, 10, 0, 0)),
            chunk("eXIf", tiff()),
            plain.copyOfRange(afterHeader, plain.size),
            ascii("$SECRET after the end"),
        )
    }

    private fun chunk(type: String, payload: ByteArray): ByteArray {
        val body = join(ascii(type), payload)
        return join(int(payload.size), body, int(CRC32().apply { update(body) }.value.toInt()))
    }

    fun webp(): ByteArray {
        val plain = ByteArrayOutputStream().also { picture().compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }.toByteArray()
        val header = bytes(0x20 or 0x08 or 0x04, 0, 0, 0, 63, 0, 0, 47, 0, 0) // the encoder's own VP8X, if any, is dropped
        var image = plain.copyOfRange(12, plain.size)
        if (String(image, 0, 4, Charsets.ISO_8859_1) == "VP8X") image = image.copyOfRange(18, image.size)
        val body =
            join(
                ascii("WEBP"), riff("VP8X", bytes(0x0C, 0, 0, 0) + header.copyOfRange(4, 10)), image,
                riff("EXIF", tiff()), riff("XMP ", ascii("<x:xmpmeta>$SECRET</x:xmpmeta>")),
            )
        return join(ascii("RIFF"), Integer.reverseBytes(body.size).let(::int), body)
    }

    private fun riff(type: String, payload: ByteArray) =
        join(ascii(type), int(Integer.reverseBytes(payload.size)), payload, ByteArray(payload.size and 1))

    // --- HEIC, MP4

    fun box(type: String, vararg payload: ByteArray): ByteArray {
        val body = join(*payload)
        return join(int(body.size + 8), ascii(type), body)
    }

    val heicImage = ByteArray(500) { (it % 250 + 1).toByte() }

    fun heic(): ByteArray {
        val exif = join(int(6), ascii("Exif\u0000\u0000"), tiff())
        val xmp = ascii("<x:xmpmeta>$SECRET</x:xmpmeta>")
        val brand = box("ftyp", ascii("heic"), int(0), ascii("mif1heic"))
        fun entry(id: Int, type: String, name: String) = box("infe", int(0x02000000), short(id), short(0), ascii(type), ascii("$name\u0000"))
        fun meta(offsets: List<Int>): ByteArray {
            val sizes = listOf(heicImage.size, exif.size, xmp.size)
            val places = offsets.indices.map { join(short(it + 1), short(0), short(1), int(offsets[it]), int(sizes[it])) }
            return box(
                "meta", int(0), box("hdlr", int(0), int(0), ascii("pict"), ByteArray(13)), box("pitm", int(0), short(1)),
                box("iinf", int(0), short(3), entry(1, "hvc1", ""), entry(2, "Exif", ""), entry(3, "mime", "\u0000application/rdf+xml")),
                box("iloc", int(0), bytes(0x44, 0), short(3), *places.toTypedArray()),
            )
        }
        val start = brand.size + meta(listOf(0, 0, 0)).size + 8
        val offsets = listOf(start, start + heicImage.size, start + heicImage.size + exif.size)
        return join(brand, meta(offsets), box("mdat", heicImage, exif, xmp), box("mpvd", mp4()))
    }

    val videoSamples = ByteArray(300) { (it % 200 + 1).toByte() }
    /** The rotation of the video: a quarter turn. */
    val matrix = join(int(0), int(0x00010000), int(0), int(-0x00010000), int(0), int(0), int(0), int(0), int(0x40000000))

    /** A phone's video: place, phone and times in the header, and a track of places beside the picture. */
    fun mp4(headerFirst: Boolean = false, wide: Boolean = false): ByteArray {
        val brand = box("ftyp", ascii("isom"), int(0), ascii("isommp42"))
        val places = ascii(PLACE)
        fun track(id: Int, handler: String, format: String, offset: Int, sizes: List<Int>) =
            box(
                "trak", box("tkhd", int(7), int(TIME), int(TIME), int(id), int(0), int(1000), ByteArray(16), matrix, int(64 shl 16), int(48 shl 16)),
                box(
                    "mdia", box("mdhd", int(0), int(TIME), int(TIME), int(1000), int(1000), int(0)),
                    box("hdlr", int(0), int(0), ascii(handler), ByteArray(13)),
                    box(
                        "minf",
                        box(
                            "stbl", box("stsd", int(0), int(1), box(format, ByteArray(8))),
                            box("stsc", int(0), int(1), int(1), int(sizes.size), int(1)),
                            box("stsz", int(0), int(0), int(sizes.size), *sizes.map(::int).toTypedArray()),
                            if (wide) box("co64", int(0), int(1), int(0), int(offset)) else box("stco", int(0), int(1), int(offset)),
                        ),
                    ),
                ),
            )
        fun header(offset: Int) =
            box(
                "moov", box("mvhd", int(0), int(TIME), int(TIME), int(1000), int(1000), ByteArray(80)),
                track(1, "vide", "avc1", offset, listOf(100, 200)),
                track(2, "meta", "camm", offset + videoSamples.size, listOf(10, places.size - 10)),
                box("udta", box("\u00A9xyz", short(places.size), short(0x15C7), places), box("\u00A9mod", ascii("$SECRET phone"))),
                box("meta", int(0), box("hdlr", int(0), int(0), ascii("mdta"), ByteArray(13)), box("ilst", ascii(PLACE))),
            )
        val data = box("mdat", videoSamples, places)
        val tail = box("uuid", ByteArray(16) { 9 }, ascii("<x:xmpmeta>$SECRET</x:xmpmeta>"))
        return if (headerFirst) join(brand, header(brand.size + header(0).size + 8), data, tail)
        else join(brand, data, header(brand.size + 8), tail)
    }

    // --- WebM

    val webmFrames = ByteArray(120) { (it % 100 + 1).toByte() }

    fun webm(sizesKnown: Boolean = true): ByteArray {
        fun element(id: String, payload: ByteArray, known: Boolean = true): ByteArray {
            val name = ByteArray(id.length / 2) { id.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val size = if (known) join(bytes(0x10 or (payload.size shr 24)), int(payload.size).copyOfRange(1, 4)) else bytes(0x01) + ByteArray(7) { -1 }
            return join(name, size, payload)
        }
        val segment =
            join(
                element("1549A966", join(element("2AD7B1", bytes(0x0F, 0x42, 0x40)), element("4461", ByteArray(8) { 3 }), element("7BA9", ascii("$SECRET title")))),
                element("1654AE6B", ByteArray(20) { 5 }),
                element("1F43B675", join(element("E7", bytes(0)), element("A3", webmFrames)), sizesKnown),
                element("1254C367", ascii("LOCATION $PLACE")),
            )
        return join(element("1A45DFA3", element("4282", ascii("webm"))), element("18538067", segment, sizesKnown))
    }
}
