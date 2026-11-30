package `in`.anshul.finances.statement

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory

class WrongPasswordException : Exception("Wrong password")
class PasswordNeededException : Exception("This file is protected with a password")

/** Opens statement files: password-protected Excel (Office agile encryption), plain .xlsx and .csv. */
object OfficeFile {
    private val CFB_SIGNATURE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())

    fun isEncrypted(data: ByteArray) = data.size > 8 && data.copyOfRange(0, 8).contentEquals(CFB_SIGNATURE)
    fun isZip(data: ByteArray) = data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()

    /** Rows of the first sheet (or the CSV), as text cells. */
    fun rows(data: ByteArray, password: String?): List<List<String>> = when {
        isEncrypted(data) -> {
            if (password.isNullOrEmpty()) throw PasswordNeededException()
            xlsxRows(decrypt(data, password))
        }
        isZip(data) -> xlsxRows(data)
        else -> csvRows(String(data, Charsets.UTF_8))
    }

    // ------------------------------------------------------------------ Compound file (OLE) streams

    private fun le(data: ByteArray) = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

    fun streams(data: ByteArray): Map<String, ByteArray> {
        val h = le(data)
        val ss = 1 shl h.getShort(0x1E).toInt()
        val mss = 1 shl h.getShort(0x20).toInt()
        val nFat = h.getInt(0x2C)
        val firstDir = h.getInt(0x30)
        val cutoff = h.getInt(0x38)
        val firstMiniFat = h.getInt(0x3C)
        val nMiniFat = h.getInt(0x40)
        var difatSector = h.getInt(0x44)
        val nDifat = h.getInt(0x48)
        fun sector(n: Int): ByteArray = data.copyOfRange((n + 1) * ss, minOf((n + 2) * ss, data.size))
        val difat = ArrayList<Int>()
        for (i in 0 until 109) difat += h.getInt(0x4C + i * 4)
        repeat(nDifat) {
            val b = le(sector(difatSector))
            for (i in 0 until ss / 4 - 1) difat += b.getInt(i * 4)
            difatSector = b.getInt(ss - 4)
        }
        val fat = ArrayList<Int>()
        for (f in difat.take(nFat)) { val b = le(sector(f)); for (i in 0 until ss / 4) fat += b.getInt(i * 4) }
        fun chain(start: Int, table: List<Int>): List<Int> {
            val out = ArrayList<Int>(); var n = start
            while (n >= 0 && n < table.size && out.size < 1_000_000) { out += n; n = table[n] }
            return out
        }
        fun join(parts: List<ByteArray>): ByteArray {
            val out = java.io.ByteArrayOutputStream(); parts.forEach { out.write(it) }; return out.toByteArray()
        }
        val dir = join(chain(firstDir, fat).map(::sector))
        data class Entry(val name: String, val type: Int, val start: Int, val size: Long)
        val entries = (0 until dir.size / 128).map { i ->
            val e = le(dir.copyOfRange(i * 128, (i + 1) * 128))
            val nl = e.getShort(0x40).toInt()
            val name = String(dir, i * 128, maxOf(nl - 2, 0), Charsets.UTF_16LE)
            Entry(name, dir[i * 128 + 0x42].toInt(), e.getInt(0x74), e.getLong(0x78) and 0xFFFFFFFFL)
        }
        val mini = join(chain(entries[0].start, fat).map(::sector))
        val miniFat = ArrayList<Int>()
        if (nMiniFat > 0) for (n in chain(firstMiniFat, fat)) { val b = le(sector(n)); for (i in 0 until ss / 4) miniFat += b.getInt(i * 4) }
        val out = HashMap<String, ByteArray>()
        for (e in entries) {
            if (e.type != 2) continue
            val raw = if (e.size < cutoff) join(chain(e.start, miniFat).map { mini.copyOfRange(it * mss, minOf((it + 1) * mss, mini.size)) })
            else join(chain(e.start, fat).map(::sector))
            out[e.name] = raw.copyOf(minOf(raw.size.toLong(), e.size).toInt())
        }
        return out
    }

    // ------------------------------------------------------------------ Agile decryption (MS-OFFCRYPTO)

    private fun attr(xml: String, tag: String, name: String): String {
        val start = xml.indexOf("<$tag")
        require(start >= 0) { "Missing $tag" }
        val end = xml.indexOf('>', start)
        val m = Regex("""\b$name="([^"]*)"""").find(xml.substring(start, end)) ?: error("Missing $name")
        return m.groupValues[1]
    }

    private fun hashName(s: String) = when (s.uppercase().replace("-", "")) {
        "SHA1" -> "SHA-1"; "SHA256" -> "SHA-256"; "SHA384" -> "SHA-384"; "SHA512" -> "SHA-512"; else -> s
    }

    private fun aesCbcDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return c.doFinal(data)
    }

    fun decrypt(data: ByteArray, password: String): ByteArray {
        val st = streams(data)
        val info = st["EncryptionInfo"] ?: error("Not an encrypted Office file")
        val xml = String(info, 8, info.size - 8, Charsets.UTF_8)
        if (!xml.contains("keyData")) error("This encryption type is not supported")
        val b64 = Base64.getDecoder()
        val kdSalt = b64.decode(attr(xml, "keyData", "saltValue"))
        val kdBlock = attr(xml, "keyData", "blockSize").toInt()
        val kdHash = MessageDigest.getInstance(hashName(attr(xml, "keyData", "hashAlgorithm")))
        val ek = xml.substring(xml.indexOf("<p:encryptedKey"))
        val spin = attr(ek, "p:encryptedKey", "spinCount").toInt()
        val salt = b64.decode(attr(ek, "p:encryptedKey", "saltValue"))
        val bits = attr(ek, "p:encryptedKey", "keyBits").toInt()
        val md = MessageDigest.getInstance(hashName(attr(ek, "p:encryptedKey", "hashAlgorithm")))
        val keyValue = b64.decode(attr(ek, "p:encryptedKey", "encryptedKeyValue"))
        val verifierInput = b64.decode(attr(ek, "p:encryptedKey", "encryptedVerifierHashInput"))
        val verifierHash = b64.decode(attr(ek, "p:encryptedKey", "encryptedVerifierHashValue"))

        md.reset(); md.update(salt); var hh = md.digest(password.toByteArray(Charsets.UTF_16LE))
        val iter = ByteArray(4)
        for (i in 0 until spin) {
            ByteBuffer.wrap(iter).order(ByteOrder.LITTLE_ENDIAN).putInt(0, i)
            md.reset(); md.update(iter); hh = md.digest(hh)
        }
        fun derive(block: ByteArray): ByteArray {
            md.reset(); md.update(hh); val k = md.digest(block)
            return ByteArray(bits / 8) { if (it < k.size) k[it] else 0x36 }
        }
        val iv = salt.copyOf(16)
        // Check the password first, so a wrong one gives a clear message instead of garbage.
        val vIn = aesCbcDecrypt(derive(byteArrayOf(0xfe.toByte(), 0xa7.toByte(), 0xd2.toByte(), 0x76, 0x3b, 0x4b, 0x9e.toByte(), 0x79)), iv, verifierInput)
            .copyOf(salt.size)
        val vHash = aesCbcDecrypt(derive(byteArrayOf(0xd7.toByte(), 0xaa.toByte(), 0x0f, 0x6d, 0x30, 0x61, 0x34, 0x4e)), iv, verifierHash)
        md.reset()
        val expect = md.digest(vIn)
        if (!vHash.copyOf(expect.size).contentEquals(expect)) throw WrongPasswordException()

        val secret = aesCbcDecrypt(derive(byteArrayOf(0x14, 0x6e, 0x0b, 0xe7.toByte(), 0xab.toByte(), 0xac.toByte(), 0xd0.toByte(), 0xd6.toByte())), iv, keyValue)
            .copyOf(bits / 8)
        val pkg = st["EncryptedPackage"] ?: error("Missing package")
        val total = le(pkg).getLong(0)
        val out = java.io.ByteArrayOutputStream()
        var i = 8; var seg = 0
        while (i < pkg.size) {
            val end = minOf(i + 4096, pkg.size)
            var chunk = pkg.copyOfRange(i, end)
            if (chunk.size % 16 != 0) chunk = chunk.copyOf(chunk.size + (16 - chunk.size % 16))
            val segBytes = ByteArray(4); ByteBuffer.wrap(segBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(0, seg)
            kdHash.reset(); kdHash.update(kdSalt); val segIv = kdHash.digest(segBytes).copyOf(kdBlock)
            out.write(aesCbcDecrypt(secret, segIv, chunk))
            i = end; seg++
        }
        return out.toByteArray().copyOf(total.toInt())
    }

    // ------------------------------------------------------------------ xlsx and csv

    fun xlsxRows(zip: ByteArray): List<List<String>> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name.startsWith("xl/sharedStrings") || e.name.startsWith("xl/worksheets/sheet") || e.name == "xl/workbook.xml") files[e.name] = z.readBytes()
                e = z.nextEntry
            }
        }
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        fun doc(b: ByteArray) = dbf.newDocumentBuilder().parse(ByteArrayInputStream(b)).documentElement
        val shared = files["xl/sharedStrings.xml"]?.let { b ->
            val si = doc(b).getElementsByTagName("si")
            (0 until si.length).map { i ->
                val ts = (si.item(i) as Element).getElementsByTagName("t")
                (0 until ts.length).joinToString("") { ts.item(it).textContent }
            }
        } ?: emptyList()
        val sheetName = files.keys.filter { it.startsWith("xl/worksheets/sheet") }.sortedWith(compareBy({ it.length }, { it })).firstOrNull()
            ?: return emptyList()
        val rows = doc(files.getValue(sheetName)).getElementsByTagName("row")
        val out = ArrayList<List<String>>()
        for (r in 0 until rows.length) {
            val cells = (rows.item(r) as Element).getElementsByTagName("c")
            val row = ArrayList<String>()
            for (c in 0 until cells.length) {
                val cell = cells.item(c) as Element
                val col = colIndex(cell.getAttribute("r"))
                while (row.size < col) row += ""
                val type = cell.getAttribute("t")
                val v = cell.getElementsByTagName("v").item(0)?.textContent
                val text = when (type) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                    "inlineStr" -> cell.getElementsByTagName("t").let { ts -> (0 until ts.length).joinToString("") { ts.item(it).textContent } }
                    else -> v ?: ""
                }
                if (col >= 0) row += text
            }
            out += row
        }
        return out
    }

    private fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }
        return n - 1
    }

    fun csvRows(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder(); var quoted = false; var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                quoted && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                !quoted && ch == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row += cell.toString(); cell.clear(); out += row; row = ArrayList()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); out += row }
        return out
    }
}
