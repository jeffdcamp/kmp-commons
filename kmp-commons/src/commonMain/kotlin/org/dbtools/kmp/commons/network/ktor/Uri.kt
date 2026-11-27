package org.dbtools.kmp.commons.network.ktor

import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLPath
import io.ktor.http.encodedPath

/**
 * A KMP-friendly URI wrapper backed by Ktor's [Url].
 * Supports both absolute URLs ("https://example.com") and relative URIs ("/path?query", "path/to").
 *
 * Like Ktor's [Url] and android.net.Uri, the plain property names return decoded values ([path], [pathSegments],
 * [fragment], [getQueryParameter]) and the `encoded*` names return the raw, percent-encoded text ([encodedPath],
 * [encodedQuery], [encodedFragment]). [toString] returns the encoded form, and `Uri.parse(uri.toString())` gives an
 * equivalent Uri.
 *
 * Create one with [parse], [String.toUri] or [Builder].
 */
class Uri private constructor(
    private val delegate: Url,
    private val isRelative: Boolean,
    // false for a relative path without a leading "/" (e.g. "foo/bar"); it is parsed with a "/" added
    private val hasLeadingSlash: Boolean = true,
) {
    /** The raw, percent-encoded path (e.g. "/a%20b/caf%C3%A9"), or "" if there is none. */
    val encodedPath: String get() = delegate.encodedPath.stripAddedLeadingSlash()

    /**
     * The decoded path (e.g. "/a b/café"), or "" if there is none. Leading and trailing "/" are kept as-is.
     *
     * An encoded "/" (%2F) is decoded to "/" (same as android.net.Uri.getPath()); use [pathSegments] or [encodedPath]
     * if that difference matters.
     */
    val path: String get() = encodedPath.decodeURLPart()

    /**
     * The decoded path segments, without empty segments (same as android.net.Uri.getPathSegments()).
     *
     * An encoded "/" (%2F) stays inside its segment: "/a%2Fb/c" -> ["a/b", "c"].
     */
    val pathSegments: List<String> get() = delegate.rawSegments.filter { it.isNotEmpty() }

    /** The decoded last path segment, or null if there are no path segments. */
    val lastPathSegment: String? get() = delegate.rawSegments.lastOrNull { it.isNotEmpty() }

    /** The lowercase scheme (e.g. "https"), or null for a relative Uri. */
    val scheme: String? get() = if (isRelative) null else delegate.protocol.name

    /** The host (e.g. "example.com"), or null for a relative Uri. */
    val host: String? get() = if (isRelative) null else delegate.host

    /** The port, or the scheme's default port (e.g. 443 for "https") when none is given. */
    val port: Int get() = delegate.port

    /** The decoded fragment (text after "#"), or "" if there is none. */
    val fragment: String get() = delegate.fragment

    /** The raw, percent-encoded fragment (text after "#"), or "" if there is none. */
    val encodedFragment: String get() = delegate.encodedFragment

    /** The raw, percent-encoded query (text after "?", without the "#fragment"), or "" if there is none. */
    val encodedQuery: String get() {
        // Not delegate.encodedQuery: it finds a "?" inside the fragment ("/p#a?b" -> "b")
        val url = delegate.toString()
        val fragmentStart = url.indexOf('#').takeIf { it != -1 } ?: url.length
        val queryStart = url.indexOf('?')
        return if (queryStart == -1 || queryStart > fragmentStart) "" else url.substring(queryStart + 1, fragmentStart)
    }

    /** The decoded query parameters ("+" is decoded to a space). */
    val parameters: Parameters get() = delegate.parameters

    /**
     * Gets the first value of a query parameter.
     *
     * @param key the decoded parameter name
     * @return the first decoded value ("+" is decoded to a space), or null if [key] is not present or has no value
     * (e.g. "?flag" or "?flag="; use [parameters] `.contains(key)` to check for those)
     */
    fun getQueryParameter(key: String): String? = parameters[key]

    /**
     * Gets all values of a query parameter.
     *
     * @param key the decoded parameter name
     * @return all decoded values, in order; an empty list if [key] has no value (e.g. "?flag"); null if [key] is not
     * present
     */
    fun getQueryParameters(key: String): List<String>? = parameters.getAll(key)

    /**
     * Creates a [Builder] to make a changed copy of this Uri. This Uri is not changed.
     *
     * @return a new Builder initialized with this Uri's scheme, host, port, path, query and fragment
     */
    fun newBuilder(): Builder {
        return Builder(URLBuilder(delegate), isRelative, hasLeadingSlash)
    }

    /**
     * Gets the encoded text of this Uri.
     *
     * @return the full encoded Uri (e.g. "https://example.com/a%20b?q=1#top"), or for a relative Uri the encoded path,
     * query and fragment (e.g. "/a%20b?q=1#top"); "" for an empty relative Uri
     */
    override fun toString(): String {
        return if (isRelative) {
            buildString {
                append(encodedPath)
                if (encodedQuery.isNotEmpty() || delegate.trailingQuery) {
                    append("?")
                    append(encodedQuery)
                }
                if (encodedFragment.isNotEmpty()) {
                    append("#")
                    append(encodedFragment)
                }
            }
        } else {
            delegate.toString()
        }
    }

    private fun String.stripAddedLeadingSlash(): String {
        return if (isRelative && !hasLeadingSlash) removePrefix("/") else this
    }

    companion object {
        private const val DUMMY_BASE = "dummy://dummy"

        // An absolute URI starts with "scheme://" (RFC 3986 scheme characters); "://" later in the query or fragment
        // (e.g. "/path?u=https://x.com") does not make it absolute.
        private val ABSOLUTE_URI_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

        /**
         * Parses an absolute URL or a relative URI. It never throws.
         *
         * @param uriString encoded text, such as "https://example.com/a%20b?q=1#top", "/path?q=1" or "path/to";
         * leading and trailing whitespace is ignored. It is absolute only if it starts with "scheme://".
         * @return the parsed Uri, or an empty relative Uri if [uriString] can't be parsed (e.g. a malformed "%" in the
         * query or fragment)
         */
        fun parse(uriString: String): Uri {
            // Ktor trims absolute urls; trim here too so a relative uri's leading whitespace isn't added after the dummy base
            val trimmed = uriString.trim()
            val isRelative = !ABSOLUTE_URI_REGEX.containsMatchIn(trimmed)
            // A relative path without a leading "/" (e.g. "foo/bar") would otherwise be appended to the dummy host
            // ("dummy://dummyfoo/bar") and lose its first segment
            val hasLeadingSlash = !isRelative || trimmed.isEmpty() || trimmed[0] in "/?#"
            val parseTarget = when {
                !isRelative -> trimmed
                hasLeadingSlash -> "$DUMMY_BASE$trimmed"
                else -> "$DUMMY_BASE/$trimmed"
            }

            return try {
                Uri(Url(parseTarget), isRelative, hasLeadingSlash)
            } catch (ignore: Exception) {
                // Fallback for empty or extremely malformed strings
                Uri(Url(DUMMY_BASE), true)
            }
        }
    }

    /**
     * A mutable builder for [Uri]. Every setter returns this builder so calls can be chained.
     *
     * A new Builder makes a relative Uri; setting a [scheme] or [host] makes it absolute.
     */
    class Builder internal constructor(
        private val urlBuilder: URLBuilder,
        private var isRelative: Boolean,
        private var hasLeadingSlash: Boolean = true,
    ) {
        /**
         * Creates an empty Builder for a relative Uri.
         */
        constructor() : this(URLBuilder(DUMMY_BASE), true)

        /**
         * Sets the scheme and makes the Uri absolute.
         *
         * @param scheme the scheme without "://" (e.g. "https" or "gospellibrary")
         * @return this builder
         */
        fun scheme(scheme: String) = apply {
            urlBuilder.protocol = URLProtocol.createOrDefault(scheme)
            isRelative = false // If you set a scheme, it's no longer relative
        }

        /**
         * Sets the host and makes the Uri absolute.
         *
         * @param host the host (e.g. "example.com")
         * @return this builder
         */
        fun host(host: String) = apply {
            urlBuilder.host = host
            isRelative = false // If you set a host, it implies absolute
        }

        /**
         * Sets the path from decoded text; it is encoded, keeping "/" as the segment separator
         * (same as android.net.Uri.Builder.path()).
         *
         * @param path decoded text (e.g. "/a b/café"); use [encodedPath] to set already-encoded text
         * @return this builder
         */
        fun path(path: String) = encodedPath(path.encodeURLPath())

        /**
         * Sets the path from already percent-encoded text; it is used as-is
         * (same as android.net.Uri.Builder.encodedPath()).
         *
         * @param encodedPath raw, percent-encoded text (e.g. "/a%20b/caf%C3%A9")
         * @return this builder
         */
        fun encodedPath(encodedPath: String) = apply {
            hasLeadingSlash = encodedPath.isEmpty() || encodedPath.startsWith("/")
            urlBuilder.encodedPath = encodedPath
        }

        /**
         * Appends decoded path segment(s) to the end of the path.
         *
         * @param segment decoded text (e.g. "a b"); a "/" in it separates segments ("/detail/abc" adds "detail" and
         * "abc")
         * @return this builder
         */
        fun appendPath(segment: String) = apply {
            urlBuilder.appendPathSegments(segment)
        }

        /**
         * Removes all query parameters, and the "?" itself.
         *
         * @return this builder
         */
        fun clearQuery() = apply {
            urlBuilder.parameters.clear()
            urlBuilder.trailingQuery = false // otherwise a parsed "/p?" keeps its "?"
        }

        /**
         * Adds a query parameter, keeping any existing values for [key].
         *
         * @param key decoded parameter name; it is encoded
         * @param value decoded value; it is encoded. If null, nothing is added.
         * @return this builder
         */
        fun appendQueryParameter(key: String, value: String?) = apply {
            if (value != null) {
                urlBuilder.parameters.append(key, value)
            }
        }

        /**
         * Sets a query parameter, replacing any existing values for [key].
         *
         * @param key decoded parameter name; it is encoded
         * @param value decoded value; it is encoded. If null, [key] is removed.
         * @return this builder
         */
        fun setQueryParameter(key: String, value: String?) = apply {
            if (value != null) {
                urlBuilder.parameters[key] = value // Replaces existing
            } else {
                urlBuilder.parameters.remove(key)
            }
        }

        /**
         * Sets the fragment (text after "#").
         *
         * @param fragment decoded text; it is encoded. "" removes the fragment.
         * @return this builder
         */
        fun fragment(fragment: String) = apply {
            urlBuilder.fragment = fragment
        }

        /**
         * Creates the Uri. The builder can still be changed and built again.
         *
         * @return a new Uri with the values set on this builder
         */
        fun build(): Uri {
            return Uri(urlBuilder.build(), isRelative, hasLeadingSlash)
        }
    }
}

/**
 * Parses this text as a [Uri]; see [Uri.parse].
 *
 * @return the parsed Uri, or an empty relative Uri if this text can't be parsed
 */
fun String.toUri(): Uri = Uri.parse(this)
