package com.personal.apptruyen.data.remote

import com.personal.apptruyen.data.model.Chapter
import com.personal.apptruyen.data.model.Genre
import com.personal.apptruyen.data.model.Story
import com.personal.apptruyen.data.repository.upgradeToHttps
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScraperSecurityPropertyTest {

    private class TestableBaseScraper(
        client: OkHttpClient,
    ) : BaseScraper(client) {
        override val sourceId: String = "test"
        override val sourceName: String = "Test"
        override val baseUrl: String = "https://example.com"

        fun exposeCleanHtml(html: String): String = cleanHtml(html)

        fun exposeValidateCoverUrl(url: String?): String = validateCoverUrl(url)

        override suspend fun search(
            keyword: String,
            completedOnly: Boolean,
        ): List<Story> = emptyList()

        override suspend fun getStoryDetail(storyUrl: String): Story = throw UnsupportedOperationException()

        override suspend fun getFirstPageChapters(storyUrl: String): StorySource.FirstPageResult = throw UnsupportedOperationException()

        override suspend fun getRemainingChapters(
            storyUrl: String,
            totalPages: Int,
            onBatchReady: suspend (List<Chapter>) -> Unit,
        ) = Unit

        override suspend fun getCompletedStories(
            page: Int,
            maleOnly: Boolean,
        ): List<Story> = emptyList()

        override suspend fun getStoriesByGenre(
            genreSlug: String,
            page: Int,
            minChapters: Int,
            completedOnly: Boolean,
            maleOnly: Boolean,
        ): List<Story> = emptyList()

        override suspend fun getGenreList(): List<Genre> = emptyList()
    }

    private val client = OkHttpClient()
    private val baseScraper = TestableBaseScraper(client)
    private val ssTruyenScraper = SsTruyenScraper(client)
    private val wikidichScraper = WikidichScraper(client)

    private val htmlFragmentArb: Arb<String> =
        Arb
            .list(
                Arb.element(
                    "hello",
                    "world",
                    "tiếng Việt",
                    "<br>",
                    "<BR/>",
                    "<p>",
                    "<P class=\"a\">",
                    "</p>",
                    "</P>",
                    "<script>",
                    "</script>",
                    "<scr<script>ipt>",
                    "<b>",
                    "</b>",
                    "<div>",
                    "</div>",
                    "<",
                    ">",
                    "\n",
                    "\n\n\n",
                    " ",
                ),
                range = 0..20,
            ).map { it.joinToString("") }

    private val spoofedLocalhostHostArb: Arb<String> =
        Arb.element(
            "localhost.evil.com",
            "127.0.0.1.evil.com",
            "localhost-proxy.com",
            "127.0.0.10",
            "localhost@evil.com",
            "127.0.0.1@evil.com",
            "evil.com",
            "sstruyen.pics",
            "wikicv.org",
        )

    private val validLocalhostUrlArb: Arb<String> =
        arbitrary {
            val scheme = Arb.element("http://", "HTTP://").bind()
            val host = Arb.element("localhost", "127.0.0.1", "LOCALHOST").bind()
            val port = Arb.int(1..65535).bind()
            "$scheme$host:$port/chapter/1"
        }

    @Test
    fun `cleanHtml strips nested and malformed tags to a trimmed idempotent fixed point`() =
        runTest {
            val nested = baseScraper.exposeCleanHtml("<scr<script>ipt>alert(1)</scr</script>ipt>")
            assertFalse(BaseScraper.CLEAN_TAG_REGEX.containsMatchIn(nested))
            assertEquals(nested, baseScraper.exposeCleanHtml(nested))
            assertEquals("alert(1)", baseScraper.exposeCleanHtml("<script>alert(1)</script>"))
            assertEquals("alert(1)>", baseScraper.exposeCleanHtml("<<script>alert(1)</script>>"))
            assertEquals("A\n\nB", baseScraper.exposeCleanHtml("<P>A</P><BR/><BR/><BR/><P>B</P>"))

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), htmlFragmentArb) { html ->
                val cleaned = baseScraper.exposeCleanHtml(html)
                assertFalse(
                    BaseScraper.CLEAN_TAG_REGEX.containsMatchIn(cleaned),
                    "Expected zero surviving HTML tags for input: $html -> $cleaned",
                )
                assertFalse(cleaned.contains("\n\n\n"), "Expected collapsed newlines: $cleaned")
                assertEquals(cleaned.trim(), cleaned)
                assertEquals(cleaned, baseScraper.exposeCleanHtml(cleaned))
            }
        }

    @Test
    fun `isLocalhostHttpUrl and all four URL upgrade helpers reject spoofed localhost prefixes`() =
        runTest {
            assertFalse(BaseScraper.isLocalhostHttpUrl("http://localhost.evil.com/a.jpg"))
            assertFalse(BaseScraper.isLocalhostHttpUrl("http://127.0.0.1.evil.com/a.jpg"))
            assertFalse(BaseScraper.isLocalhostHttpUrl("http://localhost@evil.com/a.jpg"))
            assertFalse(BaseScraper.isLocalhostHttpUrl("https://localhost:8080/a.jpg"))
            assertTrue(BaseScraper.isLocalhostHttpUrl("http://localhost/a.jpg"))
            assertTrue(BaseScraper.isLocalhostHttpUrl("HTTP://LOCALHOST:8080/a.jpg"))
            assertTrue(BaseScraper.isLocalhostHttpUrl("http://127.0.0.1:12345/a.jpg"))

            assertEquals("", baseScraper.exposeValidateCoverUrl("httpfoo"))
            assertEquals("", baseScraper.exposeValidateCoverUrl("ftp://example.com/a.jpg"))
            assertEquals("https://example.com/a.jpg", baseScraper.exposeValidateCoverUrl("HTTP://example.com/a.jpg"))
            assertEquals("https://example.com/a.jpg", wikidichScraper.fixUrl("  HTTP://example.com/a.jpg  "))
            assertEquals("https://localhost.evil.com/a.jpg", wikidichScraper.fixUrl("HTTP://localhost.evil.com/a.jpg"))
            assertEquals("https://wikicv.org/img/a.jpg", wikidichScraper.fixUrl("/img/a.jpg"))
            assertEquals("https://cdn.wikicv.org/a.jpg", wikidichScraper.fixUrl("//cdn.wikicv.org/a.jpg"))
            assertEquals("https://wikicv.org/a.jpg", wikidichScraper.fixUrl("a.jpg"))
            assertEquals("https://example.com/a.jpg", ssTruyenScraper.upgradeLegacyHttpUrl("  HTTP://example.com/a.jpg  "))
            assertEquals("https://example.com/a.jpg", upgradeToHttps("  HTTP://example.com/a.jpg  "))

            val schemeArb = Arb.element("http://", "HTTP://", "Http://")
            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), schemeArb, spoofedLocalhostHostArb) { scheme, host ->
                val raw = "  $scheme$host/path/cover.jpg  "
                assertFalse(BaseScraper.isLocalhostHttpUrl(raw), "Spoofed host must not match localhost: $raw")
                val expected = "https://$host/path/cover.jpg"
                assertEquals(expected, baseScraper.exposeValidateCoverUrl(raw))
                assertEquals(expected, ssTruyenScraper.upgradeLegacyHttpUrl(raw))
                assertEquals(expected, wikidichScraper.fixUrl(raw))
                assertEquals(expected, upgradeToHttps(raw))
            }

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), validLocalhostUrlArb) { localUrl ->
                assertTrue(BaseScraper.isLocalhostHttpUrl(localUrl), "Expected valid localhost HTTP URL: $localUrl")
                assertEquals(localUrl, baseScraper.exposeValidateCoverUrl(localUrl))
                assertEquals(localUrl, ssTruyenScraper.upgradeLegacyHttpUrl(localUrl))
                assertEquals(localUrl, wikidichScraper.fixUrl(localUrl))
                assertEquals(localUrl, upgradeToHttps(localUrl))
            }
        }

    @Test
    fun `WebViewContentLoader enforces RFC-1123 host labels and rejects userInfo spoofing`() =
        runTest {
            val malformedHosts =
                listOf(
                    ".sstruyen.pics",
                    "a..sstruyen.pics",
                    "sstruyen.pics..",
                    "evil.com/.sstruyen.pics",
                    "-bad.sstruyen.pics",
                    "bad-.sstruyen.pics",
                    "sstruyen.pics evil.com",
                    "tangthuvien.org",
                    "truyen.tangthuvien.vn",
                    "evilwikicv.org",
                    "sstruyen.pics:443",
                    "[::1]",
                )
            for (host in malformedHosts) {
                assertFalse(WebViewContentLoader.isAllowedDomain(host), "Malformed host must be blocked: $host")
            }

            assertFalse(WebViewContentLoader.isAllowedUrl("https://evil.com@sstruyen.pics/doc-truyen/test"))
            assertFalse(WebViewContentLoader.isAllowedUrl("https://@sstruyen.pics/doc-truyen/test"))
            assertFalse(WebViewContentLoader.isAllowedUrl("https://a..sstruyen.pics/doc-truyen/test"))
            assertFalse(WebViewContentLoader.isAllowedUrl("https://sstruyen.pics../doc-truyen/test"))
            assertTrue(WebViewContentLoader.isAllowedUrl("https://sub.sstruyen.pics/doc-truyen/test"))
            assertTrue(WebViewContentLoader.isAllowedUrl("https://wikicv.org./truyen/test"))

            val labelArb =
                Arb
                    .list(
                        Arb.element("a", "b", "0", "9", "m", "cdn", "sub1", "x-y"),
                        range = 1..3,
                    ).map { it.joinToString("-") }
            val allowedDomainArb = Arb.element("sstruyen.pics", "sstruyen.vn", "sstruyen.net", "wikicv.org", "wikicv.net")
            val suffixDotArb = Arb.element("", ".")

            checkAll(PropTestConfig(seed = 20261229L, iterations = 100), labelArb, allowedDomainArb, suffixDotArb) { label, domain, dot ->
                val subHost = "$label.$domain$dot"
                assertTrue(WebViewContentLoader.isAllowedDomain(subHost), "Valid subdomain must pass: $subHost")
                assertTrue(WebViewContentLoader.isAllowedUrl("https://$subHost/path"))
                assertFalse(WebViewContentLoader.isAllowedUrl("http://$subHost/path"))
                assertFalse(WebViewContentLoader.isAllowedUrl("https://attacker@$subHost/path"))
                assertFalse(WebViewContentLoader.isAllowedDomain(".$subHost"))
                assertFalse(WebViewContentLoader.isAllowedDomain("$label..$domain"))
            }
        }
}
