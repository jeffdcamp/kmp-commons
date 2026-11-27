package org.dbtools.kmp.commons.network.ktor

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class UriTest {
    // ===== path / encodedPath / pathSegments =====

    @Test
    fun `path is decoded and encodedPath is raw for spaces and non-ASCII`() {
        val uri = Uri.parse("https://example.com/a%20b/caf%C3%A9")

        assertThat(uri.path).isEqualTo("/a b/café")
        assertThat(uri.encodedPath).isEqualTo("/a%20b/caf%C3%A9")
        assertThat(uri.pathSegments).containsExactly("a b", "café")
        assertThat(uri.lastPathSegment).isEqualTo("café")
    }

    @Test
    fun `a plus sign in the path stays a plus sign`() {
        val uri = Uri.parse("https://example.com/a+b")

        assertThat(uri.path).isEqualTo("/a+b")
        assertThat(uri.pathSegments).containsExactly("a+b")
    }

    @Test
    fun `an encoded slash does not split a path segment`() {
        val uri = Uri.parse("https://example.com/a%2Fb/c")

        assertThat(uri.pathSegments).containsExactly("a/b", "c")
        assertThat(uri.encodedPath).isEqualTo("/a%2Fb/c")
        // same as android.net.Uri.getPath()
        assertThat(uri.path).isEqualTo("/a/b/c")
    }

    @Test
    fun `leading and trailing slashes are kept in the path`() {
        assertThat(Uri.parse("https://example.com/a/b/").path).isEqualTo("/a/b/")
        assertThat(Uri.parse("https://example.com/").path).isEqualTo("/")
        assertThat(Uri.parse("https://example.com").path).isEqualTo("")
        assertThat(Uri.parse("/a%20b/").path).isEqualTo("/a b/")
    }

    @Test
    fun `empty path segments are dropped`() {
        assertThat(Uri.parse("https://example.com//a///b/").pathSegments).containsExactly("a", "b")
        assertThat(Uri.parse("https://example.com/").pathSegments).isEmpty()
        assertThat(Uri.parse("https://example.com").pathSegments).isEmpty()
        assertThat(Uri.parse("https://example.com").lastPathSegment).isNull()
    }

    // ===== fragment / query =====

    @Test
    fun `fragment is decoded and encodedFragment is raw`() {
        val uri = Uri.parse("https://example.com/p#caf%C3%A9%20a+b")

        assertThat(uri.fragment).isEqualTo("café a+b")
        assertThat(uri.encodedFragment).isEqualTo("caf%C3%A9%20a+b")
    }

    @Test
    fun `query parameters are decoded and encodedQuery is raw`() {
        val uri = Uri.parse("https://example.com/p?q=caf%C3%A9+au%20lait&id=1&id=2#frag")

        assertThat(uri.getQueryParameter("q")).isEqualTo("café au lait")
        assertThat(uri.getQueryParameters("id")).isEqualTo(listOf("1", "2"))
        assertThat(uri.getQueryParameter("missing")).isNull()
        assertThat(uri.encodedQuery).isEqualTo("q=caf%C3%A9+au%20lait&id=1&id=2")
    }

    @Test
    fun `missing query and fragment are empty`() {
        val uri = Uri.parse("https://example.com/p")

        assertThat(uri.encodedQuery).isEqualTo("")
        assertThat(uri.fragment).isEqualTo("")
        assertThat(uri.encodedFragment).isEqualTo("")
    }

    // ===== relative vs absolute =====

    @Test
    fun `absolute uri has scheme and host`() {
        val uri = Uri.parse("https://example.com:8080/a/b?x=1#f")

        assertThat(uri.scheme).isEqualTo("https")
        assertThat(uri.host).isEqualTo("example.com")
        assertThat(uri.port).isEqualTo(8080)
        assertThat(uri.path).isEqualTo("/a/b")
        assertThat(uri.toString()).isEqualTo("https://example.com:8080/a/b?x=1#f")
    }

    @Test
    fun `relative uri has no scheme or host and decodes like an absolute one`() {
        val uri = Uri.parse("/a%20b/caf%C3%A9?q=a+b#x%20y")

        assertThat(uri.scheme).isNull()
        assertThat(uri.host).isNull()
        assertThat(uri.path).isEqualTo("/a b/café")
        assertThat(uri.encodedPath).isEqualTo("/a%20b/caf%C3%A9")
        assertThat(uri.pathSegments).containsExactly("a b", "café")
        assertThat(uri.getQueryParameter("q")).isEqualTo("a b")
        assertThat(uri.fragment).isEqualTo("x y")
    }

    @Test
    fun `relative uri toString keeps the encoded path and query and fragment`() {
        val uriString = "/a%20b/caf%C3%A9?q=a+b&u=x%26y#x%20y"

        assertThat(Uri.parse(uriString).toString()).isEqualTo(uriString)
    }

    @Test
    fun `relative uri with a url in its query or fragment stays relative`() {
        val uri = Uri.parse("/path?u=https://x.com")

        assertThat(uri.scheme).isNull()
        assertThat(uri.host).isNull()
        assertThat(uri.path).isEqualTo("/path")
        assertThat(uri.getQueryParameter("u")).isEqualTo("https://x.com")

        val fragmentUri = Uri.parse("/path#https://x.com")
        assertThat(fragmentUri.scheme).isNull()
        assertThat(fragmentUri.path).isEqualTo("/path")
        assertThat(fragmentUri.fragment).isEqualTo("https://x.com")
    }

    @Test
    fun `relative path without a leading slash keeps its first segment`() {
        val uri = Uri.parse("foo/bar?x=1")

        assertThat(uri.scheme).isNull()
        assertThat(uri.host).isNull()
        assertThat(uri.path).isEqualTo("foo/bar")
        assertThat(uri.encodedPath).isEqualTo("foo/bar")
        assertThat(uri.pathSegments).containsExactly("foo", "bar")
        assertThat(uri.getQueryParameter("x")).isEqualTo("1")
        assertThat(uri.toString()).isEqualTo("foo/bar?x=1")
    }

    @Test
    fun `relative uri with only a query or fragment has an empty path`() {
        assertThat(Uri.parse("?x=1").path).isEqualTo("")
        assertThat(Uri.parse("?x=1").getQueryParameter("x")).isEqualTo("1")
        assertThat(Uri.parse("#frag").path).isEqualTo("")
        assertThat(Uri.parse("#frag").fragment).isEqualTo("frag")
    }

    @Test
    fun `empty string parses to an empty relative uri`() {
        val uri = Uri.parse("")

        assertThat(uri.scheme).isNull()
        assertThat(uri.path).isEqualTo("")
        assertThat(uri.pathSegments).isEmpty()
        assertThat(uri.toString()).isEqualTo("")
    }

    @Test
    fun `leading and trailing whitespace is ignored`() {
        val relative = Uri.parse("  /a%20b/c?x=1  ")
        assertThat(relative.scheme).isNull()
        assertThat(relative.path).isEqualTo("/a b/c")
        assertThat(relative.pathSegments).containsExactly("a b", "c")
        assertThat(relative.toString()).isEqualTo("/a%20b/c?x=1")

        val absolute = Uri.parse("  https://example.com/a  ")
        assertThat(absolute.host).isEqualTo("example.com")
        assertThat(absolute.path).isEqualTo("/a")
    }

    @Test
    fun `blank string parses like an empty string`() {
        val uri = Uri.parse("   ")

        assertThat(uri.path).isEqualTo("")
        assertThat(uri.toString()).isEqualTo("")
        assertThat(uri.newBuilder().appendPath("foo").build().toString()).isEqualTo("/foo")
    }

    @Test
    fun `single relative segment without a leading slash`() {
        val uri = Uri.parse("foo")

        assertThat(uri.path).isEqualTo("foo")
        assertThat(uri.pathSegments).containsExactly("foo")
        assertThat(uri.toString()).isEqualTo("foo")
        assertThat(uri.newBuilder().build().toString()).isEqualTo("foo")
    }

    @Test
    fun `toUri parses the string`() {
        assertThat("https://example.com/a%20b".toUri().path).isEqualTo("/a b")
    }

    // ===== Builder =====

    @Test
    fun `builder path takes decoded text and encodes it`() {
        val uri = Uri.Builder()
            .scheme("https")
            .host("example.com")
            .path("/a b/café/100%")
            .build()

        assertThat(uri.toString()).isEqualTo("https://example.com/a%20b/caf%C3%A9/100%25")
        assertThat(uri.path).isEqualTo("/a b/café/100%")
        assertThat(uri.pathSegments).containsExactly("a b", "café", "100%")
    }

    @Test
    fun `builder encodedPath takes raw text as-is`() {
        val uri = Uri.Builder()
            .scheme("https")
            .host("example.com")
            .encodedPath("/a%20b/a%2Fb")
            .build()

        assertThat(uri.toString()).isEqualTo("https://example.com/a%20b/a%2Fb")
        assertThat(uri.pathSegments).containsExactly("a b", "a/b")
    }

    @Test
    fun `builder appendPath encodes segments`() {
        val uri = Uri.Builder()
            .scheme("https")
            .host("example.com")
            .appendPath("a b")
            .appendPath("café")
            .build()

        assertThat(uri.toString()).isEqualTo("https://example.com/a%20b/caf%C3%A9")
        assertThat(uri.pathSegments).containsExactly("a b", "café")
    }

    @Test
    fun `builder encodes query parameters and fragment`() {
        val uri = Uri.Builder()
            .scheme("https")
            .host("example.com")
            .path("/p")
            .appendQueryParameter("q", "a b&c")
            .fragment("x y")
            .build()

        assertThat(uri.getQueryParameter("q")).isEqualTo("a b&c")
        assertThat(uri.fragment).isEqualTo("x y")
        val reparsed = Uri.parse(uri.toString())
        assertThat(reparsed.getQueryParameter("q")).isEqualTo("a b&c")
        assertThat(reparsed.fragment).isEqualTo("x y")
    }

    @Test
    fun `builder builds a relative uri when no scheme or host is set`() {
        val uri = Uri.Builder()
            .path("/a b")
            .appendQueryParameter("q", "x y")
            .fragment("f g")
            .build()

        assertThat(uri.scheme).isNull()
        assertThat(uri.toString()).isEqualTo("/a%20b?q=x+y#f%20g")
    }

    @Test
    fun `builder keeps a relative path without a leading slash`() {
        val uri = Uri.Builder().path("foo bar").appendPath("baz").build()

        assertThat(uri.path).isEqualTo("foo bar/baz")
        assertThat(uri.toString()).isEqualTo("foo%20bar/baz")
    }

    @Test
    fun `builder clearQuery removes a trailing question mark`() {
        assertThat(Uri.parse("/p?").toString()).isEqualTo("/p?")
        assertThat(Uri.parse("/p?").newBuilder().clearQuery().build().toString()).isEqualTo("/p")
        assertThat(Uri.parse("/p?a=1#f").newBuilder().clearQuery().build().toString()).isEqualTo("/p#f")
        assertThat(Uri.parse("https://example.com/p?").newBuilder().clearQuery().build().toString())
            .isEqualTo("https://example.com/p")
    }

    @Test
    fun `absolute uri round-trips through toString and newBuilder`() {
        val uriString = "https://example.com/a%20b/caf%C3%A9/a%2Fb?q=caf%C3%A9+x#f%20g"
        val uri = Uri.parse(uriString)

        assertRoundTrips(uri)
        val rebuilt = uri.newBuilder().build()
        assertThat(rebuilt.toString()).isEqualTo(uri.toString())
        assertThat(rebuilt.pathSegments).containsExactly("a b", "café", "a/b")
    }

    @Test
    fun `relative uris round-trip through toString and newBuilder`() {
        listOf(
            "/a%20b/caf%C3%A9/a%2Fb?q=caf%C3%A9+x#f%20g",
            "foo/b%20ar?x=1",
            "/path?u=https://x.com",
            "/a/b/",
        ).forEach { uriString ->
            val uri = Uri.parse(uriString)
            assertThat(uri.toString()).isEqualTo(uriString)
            assertRoundTrips(uri)
            val rebuilt = uri.newBuilder().build()
            assertThat(rebuilt.toString()).isEqualTo(uriString)
            assertThat(rebuilt.pathSegments).isEqualTo(uri.pathSegments)
        }
    }

    @Test
    fun `newBuilder changes keep the rest of the uri`() {
        val uri = Uri.parse("https://example.com/old?a=1#f")
            .newBuilder()
            .path("/new path")
            .setQueryParameter("a", "2")
            .build()

        assertThat(uri.toString()).isEqualTo("https://example.com/new%20path?a=2#f")
    }

    @Test
    fun `builder appendPath splits on slashes`() {
        // GospelStream appends a route path ("/detail/<id>") to its deep link base uri
        assertThat(Uri.parse("gospelstream://app").newBuilder().appendPath("/detail/abc").build().toString())
            .isEqualTo("gospelstream://app/detail/abc")
        assertThat(Uri.parse("gospelstream://app").newBuilder().appendPath("/watch").build().toString())
            .isEqualTo("gospelstream://app/watch")

        val uri = Uri.parse("/watch").newBuilder().appendPath("detail/a b").build()
        assertThat(uri.toString()).isEqualTo("/watch/detail/a%20b")
        assertThat(uri.pathSegments).containsExactly("watch", "detail", "a b")
    }

    @Test
    fun `builder skips null query parameters and setQueryParameter null removes the key`() {
        val uri = Uri.parse("/p?a=1&b=2")
            .newBuilder()
            .appendQueryParameter("c", null)
            .setQueryParameter("a", null)
            .build()

        assertThat(uri.getQueryParameter("a")).isNull()
        assertThat(uri.getQueryParameter("b")).isEqualTo("2")
        assertThat(uri.getQueryParameter("c")).isNull()
        assertThat(uri.toString()).isEqualTo("/p?b=2")
    }

    // ===== more parsing edge cases =====

    @Test
    fun `custom scheme deep link`() {
        val uriString = "gospellibrary://content/x%20y/caf%C3%A9?lang=eng&id=p1#p1"
        val uri = Uri.parse(uriString)

        assertThat(uri.scheme).isEqualTo("gospellibrary")
        assertThat(uri.host).isEqualTo("content")
        assertThat(uri.path).isEqualTo("/x y/café")
        assertThat(uri.pathSegments).containsExactly("x y", "café")
        assertThat(uri.getQueryParameter("lang")).isEqualTo("eng")
        assertThat(uri.getQueryParameter("id")).isEqualTo("p1")
        assertThat(uri.fragment).isEqualTo("p1")
        assertThat(uri.toString()).isEqualTo(uriString)
        assertRoundTrips(uri)
    }

    @Test
    fun `values are decoded only once`() {
        val uri = Uri.parse("https://example.com/a%2520b?q=x%2520y#f%2520g")

        assertThat(uri.path).isEqualTo("/a%20b")
        assertThat(uri.encodedPath).isEqualTo("/a%2520b")
        assertThat(uri.pathSegments).containsExactly("a%20b")
        assertThat(uri.getQueryParameter("q")).isEqualTo("x%20y")
        assertThat(uri.fragment).isEqualTo("f%20g")
        assertRoundTrips(uri)
    }

    @Test
    fun `malformed percent encoding in the path is kept as a literal percent sign`() {
        val relative = Uri.parse("/a%zz/b%2")
        assertThat(relative.path).isEqualTo("/a%zz/b%2")
        assertThat(relative.pathSegments).containsExactly("a%zz", "b%2")
        assertThat(relative.encodedPath).isEqualTo("/a%25zz/b%252")

        val absolute = Uri.parse("https://example.com/a%zz")
        assertThat(absolute.host).isEqualTo("example.com")
        assertThat(absolute.path).isEqualTo("/a%zz")
        assertRoundTrips(absolute)
    }

    @Test
    fun `malformed percent encoding in the query or fragment does not throw`() {
        // parse() currently falls back to an empty relative uri for these
        listOf("/p?q=100%", "/p?q=a%zz", "/p#a%zz", "https://example.com/p?q=a%zz").forEach { uriString ->
            val uri = Uri.parse(uriString)
            assertThat(uri.toString()).isEqualTo("")
        }
    }

    @Test
    fun `unencoded spaces and non-ASCII are accepted`() {
        val relative = Uri.parse("/a b/café")
        assertThat(relative.path).isEqualTo("/a b/café")
        assertThat(relative.pathSegments).containsExactly("a b", "café")

        val absolute = Uri.parse("https://example.com/a b/café")
        assertThat(absolute.host).isEqualTo("example.com")
        assertThat(absolute.path).isEqualTo("/a b/café")
        assertThat(absolute.pathSegments).containsExactly("a b", "café")
    }

    @Test
    fun `query parameter without a value is present and kept in toString`() {
        val uri = Uri.parse("/p?flag&empty=&x=1")

        assertThat(uri.parameters.contains("flag")).isEqualTo(true)
        assertThat(uri.parameters.contains("empty")).isEqualTo(true)
        assertThat(uri.getQueryParameter("x")).isEqualTo("1")
        assertThat(uri.toString()).isEqualTo("/p?flag&empty=&x=1")
    }

    @Test
    fun `fragment may contain question marks and slashes`() {
        val uri = Uri.parse("/p#a?b/c")

        assertThat(uri.path).isEqualTo("/p")
        assertThat(uri.encodedQuery).isEqualTo("")
        assertThat(uri.parameters.isEmpty()).isEqualTo(true)
        assertThat(uri.fragment).isEqualTo("a?b/c")
        assertThat(uri.toString()).isEqualTo("/p#a?b/c")

        val withQuery = Uri.parse("https://example.com/p?x=1#a?b")
        assertThat(withQuery.encodedQuery).isEqualTo("x=1")
        assertThat(withQuery.fragment).isEqualTo("a?b")
        assertRoundTrips(withQuery)
    }

    @Test
    fun `scheme is lowercase and the default port is used when none is given`() {
        assertThat(Uri.parse("HTTPS://example.com/a").scheme).isEqualTo("https")
        assertThat(Uri.parse("https://example.com/a").port).isEqualTo(443)
        assertThat(Uri.parse("http://example.com/a").port).isEqualTo(80)
    }

    @Test
    fun `getQueryParameters returns null for a missing key`() {
        assertThat(Uri.parse("/p?a=1").getQueryParameters("missing")).isNull()
        assertThat(Uri.parse("/p").getQueryParameters("a")).isNull()
    }

    private fun assertRoundTrips(uri: Uri) {
        val reparsed = Uri.parse(uri.toString())
        assertThat(reparsed.toString()).isEqualTo(uri.toString())
        assertThat(reparsed.scheme).isEqualTo(uri.scheme)
        assertThat(reparsed.host).isEqualTo(uri.host)
        assertThat(reparsed.path).isEqualTo(uri.path)
        assertThat(reparsed.encodedPath).isEqualTo(uri.encodedPath)
        assertThat(reparsed.pathSegments).isEqualTo(uri.pathSegments)
        assertThat(reparsed.encodedQuery).isEqualTo(uri.encodedQuery)
        assertThat(reparsed.fragment).isEqualTo(uri.fragment)
    }
}
