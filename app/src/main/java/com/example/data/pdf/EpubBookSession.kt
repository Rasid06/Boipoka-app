package com.example.data.pdf

import android.text.Html
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

private const val EPUB_TAG = "EpubBookSession"

sealed interface EpubContentBlock {
    data class Heading(val text: String, val level: Int = 2) : EpubContentBlock
    data class Paragraph(
        val plainText: String,
        val isItalic: Boolean = false,
        val isBold: Boolean = false,
        val isQuote: Boolean = false
    ) : EpubContentBlock
    data class ImageBlock(val imageBytes: ByteArray, val altText: String = "") : EpubContentBlock {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ImageBlock) return false
            return altText == other.altText && imageBytes.contentEquals(other.imageBytes)
        }

        override fun hashCode(): Int {
            var result = imageBytes.contentHashCode()
            result = 31 * result + altText.hashCode()
            return result
        }
    }
}

data class EpubPage(
    val pageIndex: Int,
    val chapterTitle: String,
    val paragraphs: List<String>,
    val plainText: String,
    val blocks: List<EpubContentBlock> = paragraphs.map { EpubContentBlock.Paragraph(it) }
)

data class EpubMetadata(
    val title: String,
    val author: String,
    val pageCount: Int
)

/**
 * Pure-Kotlin EPUB 2/3 parser and rich reflowable page session.
 * Zero external dependencies — parses META-INF/container.xml, OPF manifest/spine,
 * extracts cover art, inline chapter images, headings, blockquotes, and emphasis formatting,
 * and splits chapters cleanly into readable virtual pages with TOC and search.
 */
class EpubBookSession(private val file: File) {

    private var _pages: List<EpubPage> = emptyList()
    private var _tocEntries: List<PdfTocEntry> = emptyList()
    private var _title: String = ""
    private var _author: String = ""

    val pages: List<EpubPage> get() = _pages
    val tocEntries: List<PdfTocEntry> get() = _tocEntries
    val pageCount: Int get() = _pages.size
    val title: String get() = _title
    val author: String get() = _author

    suspend fun open(): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext false
        try {
            val parsed = parseEpubFile(file, includeImages = true) ?: return@withContext false
            _title = parsed.title
            _author = parsed.author
            _pages = parsed.pages
            _tocEntries = parsed.toc
            _pages.isNotEmpty()
        } catch (e: Exception) {
            Log.e(EPUB_TAG, "Failed to open EPUB ${file.name}", e)
            false
        }
    }

    fun getPage(pageIndex: Int): EpubPage? = _pages.getOrNull(pageIndex)

    fun getPagePlainText(pageIndex: Int): String = _pages.getOrNull(pageIndex)?.plainText.orEmpty()

    suspend fun searchInBook(
        query: String,
        maxMatches: Int = 80,
        onProgress: (scannedPages: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): List<PdfSearchMatch> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        if (needle.length < 2 || _pages.isEmpty()) return@withContext emptyList()
        val matches = mutableListOf<PdfSearchMatch>()
        val total = _pages.size
        for (idx in 0 until total) {
            currentCoroutineContext().ensureActive()
            val text = _pages[idx].plainText
            if (text.isNotBlank()) {
                PdfBookSession.buildSearchMatchForText(idx, text, needle)?.let { matches.add(it) }
            }
            if ((idx + 1) % 10 == 0 || idx == total - 1) {
                onProgress(idx + 1, total)
            }
            if (matches.size >= maxMatches) break
        }
        matches
    }

    private data class ParsedEpub(
        val title: String,
        val author: String,
        val pages: List<EpubPage>,
        val toc: List<PdfTocEntry>
    )

    companion object {
        private const val TARGET_CHARS_PER_PAGE = 1450
        private const val MAX_INLINE_IMAGE_BYTES = 2 * 1024 * 1024
        private const val MAX_TOTAL_EPUB_BYTES = 64L * 1024L * 1024L
        private const val MAX_TOTAL_INLINE_IMAGE_BYTES = 12L * 1024L * 1024L

        fun isValidEpubZip(file: File): Boolean {
            if (!file.exists() || file.length() < 32L) return false
            return try {
                ZipFile(file).use { zip ->
                    zip.getEntry("META-INF/container.xml") != null ||
                        zip.entries().asSequence().any { it.name.endsWith(".opf", ignoreCase = true) }
                }
            } catch (_: Exception) {
                false
            }
        }

        fun inspectEpub(file: File): EpubMetadata? {
            return try {
                val parsed = parseEpubFile(file, includeImages = false) ?: return null
                EpubMetadata(
                    title = parsed.title,
                    author = parsed.author,
                    pageCount = parsed.pages.size.coerceAtLeast(1)
                )
            } catch (e: Exception) {
                Log.w(EPUB_TAG, "Failed to inspect EPUB", e)
                null
            }
        }

        /**
         * Extracts the EPUB's cover image (if present in OPF metadata or manifest) to `outputFile`.
         * Returns the saved file path on success, or empty string if no cover image is bundled.
         */
        fun extractCoverImageToFile(epubFile: File, outputFile: File): String {
            if (!epubFile.exists()) return ""
            return try {
                ZipFile(epubFile).use { zip ->
                    val opfPath = resolveOpfPath(zip) ?: return ""
                    val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                    val opfXml = readZipText(zip, opfPath) ?: return ""
                    val manifestMap = parseManifestItems(opfXml)

                    // 1. EPUB 2 <meta name="cover" content="cover-id"/>
                    val metaCoverId = Regex("""<meta\b[^>]*name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(opfXml)?.groupValues?.getOrNull(1)
                        ?: Regex("""<meta\b[^>]*content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                            .find(opfXml)?.groupValues?.getOrNull(1)

                    // 2. EPUB 3 properties="cover-image"
                    val epub3CoverHref = Regex("""<item\b[^>]*properties\s*=\s*["'][^"']*cover-image[^"']*["'][^>]*href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(opfXml)?.groupValues?.getOrNull(1)
                        ?: Regex("""<item\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*properties\s*=\s*["'][^"']*cover-image[^"']*["']""", RegexOption.IGNORE_CASE)
                            .find(opfXml)?.groupValues?.getOrNull(1)

                    // 3. Heuristic fallback: image entry with "cover" in its name
                    val coverHref = epub3CoverHref
                        ?: metaCoverId?.let { manifestMap[it] }
                        ?: manifestMap.values.firstOrNull { href ->
                            val low = href.lowercase()
                            low.contains("cover") && (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png") || low.endsWith(".webp"))
                        }

                    val coverZipPath = coverHref?.let { normalizePath(opfDir + it) }
                        ?: zip.entries().asSequence()
                            .map { it.name }
                            .firstOrNull { name ->
                                val low = name.lowercase()
                                low.contains("cover") && (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png"))
                            }
                        ?: return ""

                    val bytes = readZipBytes(zip, coverZipPath) ?: return ""
                    if (bytes.size < 256 || bytes.size > 8 * 1024 * 1024) return ""
                    outputFile.parentFile?.mkdirs()
                    outputFile.writeBytes(bytes)
                    outputFile.absolutePath
                }
            } catch (e: Exception) {
                Log.w(EPUB_TAG, "Could not extract EPUB cover", e)
                ""
            }
        }

        private fun parseEpubFile(file: File, includeImages: Boolean): ParsedEpub? {
            ZipFile(file).use { zip ->
                val opfPath = resolveOpfPath(zip) ?: return null
                val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val opfXml = readZipText(zip, opfPath) ?: return null

                val title = extractXmlTagValue(opfXml, "dc:title")
                    ?: extractXmlTagValue(opfXml, "title")
                    ?: file.nameWithoutExtension
                val author = extractXmlTagValue(opfXml, "dc:creator")
                    ?: extractXmlTagValue(opfXml, "creator")
                    ?: "EPUB eBook"

                val manifestMap = parseManifestItems(opfXml)
                val spineIdRefs = parseSpineIdRefs(opfXml)

                val htmlPaths = if (spineIdRefs.isNotEmpty()) {
                    spineIdRefs.mapNotNull { idRef ->
                        manifestMap[idRef]?.let { href -> normalizePath(opfDir + href) }
                    }
                } else {
                    zip.entries().asSequence()
                        .map { it.name }
                        .filter {
                            it.endsWith(".xhtml", true) ||
                                it.endsWith(".html", true) ||
                                it.endsWith(".htm", true)
                        }
                        .sorted()
                        .toList()
                }

                val pages = mutableListOf<EpubPage>()
                val toc = mutableListOf<PdfTocEntry>()
                var totalUncompressedBytes = 0L
                var totalInlineImageBytes = 0L

                htmlPaths.forEachIndexed { chapterIdx, entryPath ->
                    if (totalUncompressedBytes >= MAX_TOTAL_EPUB_BYTES) return@forEachIndexed
                    val rawHtml = readZipText(zip, entryPath) ?: return@forEachIndexed
                    totalUncompressedBytes += rawHtml.toByteArray(Charsets.UTF_8).size
                    if (totalUncompressedBytes > MAX_TOTAL_EPUB_BYTES) return@forEachIndexed
                    val chapterDir = entryPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                    val extractedTitle = extractHeadingFromHtml(rawHtml)
                        ?.take(90)
                        ?: "Chapter ${chapterIdx + 1}"
                    val blocks = htmlToRichBlocks(
                        html = rawHtml,
                        imageResolver = if (includeImages) { src ->
                            if (totalInlineImageBytes >= MAX_TOTAL_INLINE_IMAGE_BYTES) {
                                null
                            } else {
                                val resolved = normalizePath(chapterDir + src.substringBefore('#').substringBefore('?'))
                                val imgBytes = readZipBytes(zip, resolved)?.takeIf { it.size in 128..MAX_INLINE_IMAGE_BYTES }
                                if (imgBytes != null && totalInlineImageBytes + imgBytes.size <= MAX_TOTAL_INLINE_IMAGE_BYTES) {
                                    totalInlineImageBytes += imgBytes.size
                                    totalUncompressedBytes += imgBytes.size
                                    imgBytes
                                } else {
                                    null
                                }
                            }
                        } else null
                    )
                    if (blocks.isEmpty()) return@forEachIndexed

                    val chapterStartPage = pages.size
                    toc.add(PdfTocEntry(title = extractedTitle, pageIndex = chapterStartPage, level = 0))

                    val blockChunk = mutableListOf<EpubContentBlock>()
                    val paraChunk = mutableListOf<String>()
                    var charCount = 0

                    fun flushPage() {
                        if (blockChunk.isEmpty()) return
                        val safeParas = if (paraChunk.isNotEmpty()) paraChunk.toList() else listOf(extractedTitle)
                        pages.add(
                            EpubPage(
                                pageIndex = pages.size,
                                chapterTitle = extractedTitle,
                                paragraphs = safeParas,
                                plainText = safeParas.joinToString("\n\n"),
                                blocks = blockChunk.toList()
                            )
                        )
                        blockChunk.clear()
                        paraChunk.clear()
                        charCount = 0
                    }

                    for (block in blocks) {
                        val blockWeight = when (block) {
                            is EpubContentBlock.Heading -> block.text.length + 60
                            is EpubContentBlock.Paragraph -> block.plainText.length
                            is EpubContentBlock.ImageBlock -> 350
                        }
                        if (blockChunk.isNotEmpty() && charCount + blockWeight > TARGET_CHARS_PER_PAGE) {
                            flushPage()
                        }
                        blockChunk.add(block)
                        when (block) {
                            is EpubContentBlock.Heading -> paraChunk.add(block.text)
                            is EpubContentBlock.Paragraph -> paraChunk.add(block.plainText)
                            is EpubContentBlock.ImageBlock -> {
                                if (block.altText.isNotBlank()) paraChunk.add("[${block.altText}]")
                            }
                        }
                        charCount += blockWeight
                    }
                    flushPage()
                }

                if (pages.isEmpty()) return null
                return ParsedEpub(
                    title = title.trim().ifBlank { "Imported EPUB" },
                    author = author.trim().ifBlank { "EPUB eBook" },
                    pages = pages,
                    toc = toc
                )
            }
        }

        private fun resolveOpfPath(zip: ZipFile): String? {
            val containerXml = readZipText(zip, "META-INF/container.xml")
            if (containerXml != null) {
                val match = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(containerXml)
                if (match != null) return match.groupValues[1].trim()
            }
            return zip.entries().asSequence()
                .map { it.name }
                .firstOrNull { it.endsWith(".opf", ignoreCase = true) }
        }

        private fun readZipText(zip: ZipFile, path: String): String? {
            val bytes = readZipBytes(zip, path) ?: return null
            return bytes.toString(Charset.forName("UTF-8"))
        }

        private const val MAX_ZIP_ENTRY_BYTES = 16 * 1024 * 1024

        private fun readZipBytes(zip: ZipFile, path: String): ByteArray? {
            val clean = path.removePrefix("/")
            val decoded = runCatching { java.net.URLDecoder.decode(clean, "UTF-8") }.getOrDefault(clean)
            val entry = zip.getEntry(path)
                ?: zip.getEntry(clean)
                ?: zip.getEntry(decoded)
                ?: zip.entries().asSequence().firstOrNull {
                    it.name.equals(clean, ignoreCase = true) || it.name.equals(decoded, ignoreCase = true)
                }
                ?: return null
            if (entry.size > MAX_ZIP_ENTRY_BYTES) return null
            return zip.getInputStream(entry).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_ZIP_ENTRY_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }

        private fun extractXmlTagValue(xml: String, tagName: String): String? {
            val regex = Regex("""<$tagName[^>]*>(.*?)</$tagName>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val raw = regex.find(xml)?.groupValues?.getOrNull(1) ?: return null
            return stripHtml(raw).takeIf { it.isNotBlank() }
        }

        private fun parseManifestItems(opfXml: String): Map<String, String> {
            val map = linkedMapOf<String, String>()
            val itemRegex = Regex("""<item\b([^>]+)/?>""", RegexOption.IGNORE_CASE)
            val idRegex = Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val hrefRegex = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            itemRegex.findAll(opfXml).forEach { match ->
                val attrs = match.groupValues[1]
                val id = idRegex.find(attrs)?.groupValues?.getOrNull(1)
                val href = hrefRegex.find(attrs)?.groupValues?.getOrNull(1)
                if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                    map[id] = href
                }
            }
            return map
        }

        private fun parseSpineIdRefs(opfXml: String): List<String> {
            val list = mutableListOf<String>()
            val itemRefRegex = Regex("""<itemref\b[^>]*\bidref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            itemRefRegex.findAll(opfXml).forEach { match ->
                val ref = match.groupValues[1].trim()
                if (ref.isNotEmpty()) list.add(ref)
            }
            return list
        }

        private fun extractHeadingFromHtml(html: String): String? {
            val headingRegex = Regex("""<(h1|h2|h3|title)[^>]*>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val raw = headingRegex.find(html)?.groupValues?.getOrNull(2) ?: return null
            return stripHtml(raw).replace(Regex("\\s+"), " ").trim().takeIf { it.length in 2..110 }
        }

        internal fun htmlToRichBlocks(
            html: String,
            imageResolver: ((String) -> ByteArray?)? = null
        ): List<EpubContentBlock> {
            val body = Regex("""<body[^>]*>(.*)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1) ?: html
            val withoutScripts = body
                .replace(Regex("""<script[^>]*>.*?</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                .replace(Regex("""<style[^>]*>.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")

            val blocks = mutableListOf<EpubContentBlock>()
            val tokenRegex = Regex(
                """<(h[1-4]|p|blockquote|li)\b[^>]*>(.*?)</\1>|<img\b([^>]+)/?>|<image\b([^>]+)/?>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val srcRegex = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val altRegex = Regex("""alt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

            for (match in tokenRegex.findAll(withoutScripts)) {
                val tag = match.groupValues[1].lowercase()
                val inner = match.groupValues[2]
                val imgAttrs = match.groupValues[3].ifBlank { match.groupValues[4] }

                if (imgAttrs.isNotBlank()) {
                    if (imageResolver != null) {
                        val src = srcRegex.find(imgAttrs)?.groupValues?.getOrNull(1)
                        val alt = altRegex.find(imgAttrs)?.groupValues?.getOrNull(1).orEmpty().trim()
                        if (!src.isNullOrBlank()) {
                            imageResolver(src)?.let { bytes ->
                                blocks.add(EpubContentBlock.ImageBlock(bytes, alt))
                            }
                        }
                    }
                    continue
                }

                // Also extract inline <img> tags nested inside <p> or <div>
                if (imageResolver != null && inner.contains("<img", ignoreCase = true)) {
                    Regex("""<img\b([^>]+)/?>""", RegexOption.IGNORE_CASE).findAll(inner).forEach { imgMatch ->
                        val src = srcRegex.find(imgMatch.groupValues[1])?.groupValues?.getOrNull(1)
                        val alt = altRegex.find(imgMatch.groupValues[1])?.groupValues?.getOrNull(1).orEmpty().trim()
                        if (!src.isNullOrBlank()) {
                            imageResolver(src)?.let { bytes ->
                                blocks.add(EpubContentBlock.ImageBlock(bytes, alt))
                            }
                        }
                    }
                }

                val cleanText = stripHtml(inner).replace(Regex("\\s+"), " ").trim()
                if (cleanText.length < 2) continue

                when {
                    tag.startsWith("h") -> {
                        val lvl = tag.removePrefix("h").toIntOrNull() ?: 2
                        blocks.add(EpubContentBlock.Heading(cleanText, lvl))
                    }
                    tag == "blockquote" -> {
                        blocks.add(EpubContentBlock.Paragraph(cleanText, isItalic = true, isQuote = true))
                    }
                    else -> {
                        val trimmedInner = inner.trim()
                        val italic = trimmedInner.startsWith("<em", true) || trimmedInner.startsWith("<i", true)
                        val bold = trimmedInner.startsWith("<strong", true) || trimmedInner.startsWith("<b", true)
                        blocks.add(EpubContentBlock.Paragraph(cleanText, isItalic = italic, isBold = bold))
                    }
                }
            }

            if (blocks.isEmpty()) {
                return htmlToParagraphs(html).map { EpubContentBlock.Paragraph(it) }
            }
            return blocks
        }

        internal fun htmlToParagraphs(html: String): List<String> {
            val body = Regex("""<body[^>]*>(.*)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1) ?: html
            val withoutScripts = body
                .replace(Regex("""<script[^>]*>.*?</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                .replace(Regex("""<style[^>]*>.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            val delimiter = "|||BOIPOKA_PARA|||"
            val marked = withoutScripts
                .replace(Regex("""</(p|div|h1|h2|h3|h4|h5|h6|li|blockquote|tr)>""", RegexOption.IGNORE_CASE), delimiter)
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), delimiter)
            return marked
                .split(delimiter)
                .map { chunk ->
                    stripHtml(chunk)
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                }
                .filter { it.length >= 2 }
        }

        private fun stripHtml(raw: String): String {
            return try {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString()
            } catch (_: Throwable) {
                raw.replace(Regex("<[^>]+>"), " ")
                    .replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
            }
        }

        private fun normalizePath(path: String): String {
            val parts = mutableListOf<String>()
            path.split("/").forEach { segment ->
                when {
                    segment.isEmpty() || segment == "." -> {}
                    segment == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                    else -> parts.add(segment)
                }
            }
            return parts.joinToString("/")
        }
    }
}
