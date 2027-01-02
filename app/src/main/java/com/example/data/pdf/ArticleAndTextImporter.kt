package com.example.data.pdf

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ImportedArticleBook(
    val title: String,
    val author: String,
    val epubFile: File,
    val pageCount: Int
)

/**
 * Converts plain text files (.txt / .md), pasted study notes, or Web Article URLs into clean,
 * UTF-8 EPUB 3 books stored locally so they work with BoiPoka's full Reader, Translation,
 * Audiobook, Highlights, Quiz, and Ask Your Book engines.
 */
object ArticleAndTextImporter {

    suspend fun importFromText(
        context: Context,
        title: String,
        author: String = "BoiPoka Note",
        rawText: String,
        booksDir: File
    ): Result<ImportedArticleBook> = withContext(Dispatchers.IO) {
        val cleaned = rawText.replace("\r\n", "\n").trim()
        if (cleaned.length < 10) {
            return@withContext Result.failure(IllegalArgumentException("অনুগ্রহ করে অন্তত ১০ অক্ষরের লেখা দিন।"))
        }
        val safeTitle = title.trim().ifBlank {
            cleaned.lineSequence().firstOrNull { it.trim().length >= 3 }?.trim()?.take(60) ?: "Imported Note"
        }
        val paragraphs = cleaned
            .split(Regex("\\n\\s*\\n+"))
            .flatMap { block ->
                if (block.length > 900) block.split("\n") else listOf(block)
            }
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }

        createEpubBookFile(
            booksDir = booksDir,
            title = safeTitle,
            author = author.trim().ifBlank { "BoiPoka Note" },
            paragraphs = paragraphs
        )
    }

    suspend fun importFromTextUri(
        context: Context,
        uri: Uri,
        displayName: String?,
        booksDir: File
    ): Result<ImportedArticleBook> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                readUtf8Bounded(stream, MAX_WEB_ARTICLE_BYTES)
            } ?: return@withContext Result.failure(IllegalStateException("টেক্সট ফাইল পড়া যায়নি।"))
            val title = displayName
                ?.substringBeforeLast('.')
                ?.trim()
                ?.ifBlank { "Imported Text" }
                ?: "Imported Text"
            importFromText(
                context = context,
                title = title,
                author = "Text Document",
                rawText = raw,
                booksDir = booksDir
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal const val MAX_WEB_ARTICLE_BYTES = 3 * 1024 * 1024 // 3 MB safety cap
    private const val MAX_WEB_REDIRECTS = 3

    internal fun isSafePublicWebHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.US).trim('[', ']')
        if (host.isBlank() || host.contains(" ")) return false
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host == "::1" ||
            host == "0:0:0:0:0:0:0:1"
        ) {
            return false
        }
        // Fast literal IPv4 checks (loopback, RFC1918 private, link-local / cloud metadata, unspecified)
        val ipv4Parts = host.split(".")
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            val a = ipv4Parts[0].toInt()
            val b = ipv4Parts[1].toInt()
            if (a == 0 || a == 10 || a == 127) return false
            if (a == 169 && b == 254) return false
            if (a == 192 && b == 168) return false
            if (a == 172 && b in 16..31) return false
            if (a == 100 && b in 64..127) return false // CGNAT
            if (a >= 224) return false // multicast / reserved
            return true
        }
        if (host.contains(":") && (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80"))) {
            return false
        }
        return host.contains(".")
    }

    internal fun isPublicInetAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return false
        }
        val bytes = addr.address
        fun isPrivateIpv4(a: Int, b: Int): Boolean {
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 169 && b == 254) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
            if (a == 100 && b in 64..127) return true
            if (a >= 224) return true
            return false
        }
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            if (isPrivateIpv4(a, b)) return false
        } else if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xFF
            // IPv6 Unique Local Address (fc00::/7)
            if ((first and 0xFE) == 0xFC) return false
            // IPv4-mapped IPv6 (::ffff:a.b.c.d)
            val isIpv4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            if (isIpv4Mapped) {
                val a = bytes[12].toInt() and 0xFF
                val b = bytes[13].toInt() and 0xFF
                if (isPrivateIpv4(a, b)) return false
            }
        }
        return true
    }

    internal fun readUtf8Bounded(input: InputStream, maxBytes: Int = MAX_WEB_ARTICLE_BYTES): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    suspend fun importFromWebUrl(
        urlString: String,
        booksDir: File
    ): Result<ImportedArticleBook> = withContext(Dispatchers.IO) {
        val normalizedUrl = urlString.trim().let { raw ->
            when {
                raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
                raw.contains(".") -> "https://$raw"
                else -> raw
            }
        }
        if (!normalizedUrl.startsWith("http://", ignoreCase = true) &&
            !normalizedUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext Result.failure(IllegalArgumentException("সঠিক ওয়েব লিংক (https://...) দিন।"))
        }

        try {
            var currentUrl = URL(normalizedUrl)
            var redirects = 0
            var html = ""
            while (true) {
                val scheme = currentUrl.protocol.lowercase(Locale.US)
                if (scheme != "http" && scheme != "https") {
                    return@withContext Result.failure(IllegalArgumentException("শুধু http বা https লিংক সমর্থিত।"))
                }
                val host = currentUrl.host.orEmpty()
                if (!isSafePublicWebHost(host)) {
                    return@withContext Result.failure(IllegalArgumentException("নিরাপত্তার কারণে লোকাল বা প্রাইভেট নেটওয়ার্ক লিংক ইমপোর্ট করা যাবে না।"))
                }
                val resolved = InetAddress.getAllByName(host)
                if (resolved.isEmpty() || resolved.any { !isPublicInetAddress(it) }) {
                    return@withContext Result.failure(IllegalArgumentException("নিরাপত্তার কারণে এই হোস্ট থেকে আর্টিকেল লোড করা যাবে না।"))
                }

                val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 15_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) BoiPokaStudio/14.0")
                }
                try {
                    val code = conn.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        val location = conn.getHeaderField("Location")
                        if (location.isNullOrBlank() || redirects >= MAX_WEB_REDIRECTS) {
                            return@withContext Result.failure(IllegalStateException("অতিরিক্ত রিডাইরেক্টের কারণে পেজ লোড করা যায়নি।"))
                        }
                        currentUrl = URI(currentUrl.toString()).resolve(location).toURL()
                        redirects += 1
                        continue
                    }
                    if (code !in 200..299) {
                        return@withContext Result.failure(IllegalStateException("ওয়েবপেজ লোড করা যায়নি (HTTP $code)।"))
                    }
                    val contentLen = conn.contentLengthLong
                    if (contentLen > MAX_WEB_ARTICLE_BYTES) {
                        return@withContext Result.failure(IllegalStateException("ওয়েবপেজটি ৩ MB-এর চেয়ে বড়, তাই ইমপোর্ট করা যায়নি।"))
                    }
                    html = conn.inputStream.use { readUtf8Bounded(it, MAX_WEB_ARTICLE_BYTES) }
                    break
                } finally {
                    conn.disconnect()
                }
            }

            val parsed = extractReadableArticleFromHtml(html, fallbackHost = currentUrl.host.orEmpty())
            if (parsed.second.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("এই লিংক থেকে পড়ার মতো লেখা পাওয়া যায়নি।"))
            }

            createEpubBookFile(
                booksDir = booksDir,
                title = parsed.first,
                author = currentUrl.host.removePrefix("www.").ifBlank { "Web Article" },
                paragraphs = parsed.second
            )
        } catch (e: Exception) {
            Result.failure(IllegalStateException("ওয়েব আর্টিকেল ডাউনলোড ব্যর্থ: ${e.localizedMessage ?: "নেটওয়ার্ক ত্রুটি"}"))
        }
    }

    internal fun extractReadableArticleFromHtml(html: String, fallbackHost: String = ""): Pair<String, List<String>> {
        val title = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.let { decodeBasicEntities(it) }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(90)
            ?.ifBlank { null }
            ?: fallbackHost.ifBlank { "Web Article" }

        val mainRegion = Regex("""<article[^>]*>(.*?)</article>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?: Regex("""<main[^>]*>(.*?)</main>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)
            ?: Regex("""<body[^>]*>(.*?)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)
            ?: html

        val cleaned = mainRegion
            .replace(Regex("""<(script|style|noscript|nav|footer|header|aside|form)[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")

        val pMatches = Regex("""<(p|h1|h2|h3|blockquote|li)[^>]*>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(cleaned)
            .map { match ->
                decodeBasicEntities(match.groupValues[2].replace(Regex("<[^>]+>"), " "))
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.length >= 18 }
            .toList()

        val paragraphs = if (pMatches.isNotEmpty()) {
            pMatches
        } else {
            decodeBasicEntities(cleaned.replace(Regex("<[^>]+>"), "\n"))
                .split(Regex("\\n+"))
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.length >= 20 }
        }

        return title to paragraphs
    }

    internal fun createEpubBookFile(
        booksDir: File,
        title: String,
        author: String,
        paragraphs: List<String>
    ): Result<ImportedArticleBook> {
        if (paragraphs.isEmpty()) {
            return Result.failure(IllegalArgumentException("কোনো পাঠ্য অনুচ্ছেদ পাওয়া যায়নি।"))
        }
        return try {
            booksDir.mkdirs()
            val id = "article_${System.currentTimeMillis()}"
            val outFile = File(booksDir, "$id.epub")

            val escapedTitle = escapeXml(title)
            val escapedAuthor = escapeXml(author)
            val bodyHtml = buildString {
                append("<h1>").append(escapedTitle).append("</h1>\n")
                for (para in paragraphs) {
                    append("<p>").append(escapeXml(para)).append("</p>\n")
                }
            }
            val xhtml = """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head><title>$escapedTitle</title></head>
<body>
$bodyHtml
</body>
</html>"""

            val containerXml = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""

            val opfXml = """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="uid">$id</dc:identifier>
    <dc:title>$escapedTitle</dc:title>
    <dc:creator>$escapedAuthor</dc:creator>
    <dc:language>en</dc:language>
  </metadata>
  <manifest>
    <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
  </spine>
</package>"""

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
                val mimeBytes = "application/epub+zip".toByteArray(StandardCharsets.US_ASCII)
                val mimeEntry = ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mimeBytes.size.toLong()
                    compressedSize = mimeBytes.size.toLong()
                    crc = CRC32().apply { update(mimeBytes) }.value
                }
                zip.putNextEntry(mimeEntry)
                zip.write(mimeBytes)
                zip.closeEntry()

                writeZipString(zip, "META-INF/container.xml", containerXml)
                writeZipString(zip, "OEBPS/content.opf", opfXml)
                writeZipString(zip, "OEBPS/chapter1.xhtml", xhtml)
            }

            val inspected = EpubBookSession.inspectEpub(outFile)
            Result.success(
                ImportedArticleBook(
                    title = title,
                    author = author,
                    epubFile = outFile,
                    pageCount = inspected?.pageCount ?: 1
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeZipString(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun escapeXml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]{1,6});")

    private fun decodeBasicEntities(raw: String): String {
        val named = raw.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&rsquo;", "’")
            .replace("&lsquo;", "‘")
            .replace("&rdquo;", "”")
            .replace("&ldquo;", "“")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
        val withNumeric = NUMERIC_ENTITY_REGEX.replace(named) { m ->
            val token = m.groupValues[1]
            val codePoint = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (codePoint != null && codePoint in 32..0x10FFFF && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                m.value
            }
        }
        return withNumeric.replace("&amp;", "&")
    }
}
