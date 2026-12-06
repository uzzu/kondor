// Ported from Go's net/url (BSD-style license, Copyright 2009 The Go Authors); the code follows the original.
@file:Suppress(
    "ReturnCount",
    "CyclomaticComplexMethod",
    "MagicNumber",
    "ComplexCondition",
    "NestedBlockDepth",
    "ThrowsCount",
)

package co.uzzu.kondor.url

/** Raised when [GoUrl.parse] rejects a URL, with Go's message. */
class GoUrlException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * A URL as Go's net/url parses it, which is what Hugo's `urls.Parse` returns. Strings are UTF-8, as in Go;
 * a percent escape that does not decode to valid UTF-8 becomes U+FFFD.
 */
class GoUrl private constructor() {
    var scheme: String = ""
        private set
    var opaque: String = ""
        private set
    var user: GoUserinfo? = null
        private set
    var host: String = ""
        private set
    var path: String = ""
        private set
    var rawPath: String = ""
        private set
    var omitHost: Boolean = false
        private set
    var forceQuery: Boolean = false
        private set
    var rawQuery: String = ""
        private set
    var fragment: String = ""
        private set
    var rawFragment: String = ""
        private set

    /** Go's URL.IsAbs: whether the URL has a scheme. */
    val isAbs: Boolean get() = scheme.isNotEmpty()

    /** Go's URL.Hostname: the host without the port and the brackets of an IPv6 address. */
    val hostname: String get() = splitHostPort(host).first

    /** Go's URL.Port. */
    val port: String get() = splitHostPort(host).second

    /** Go's URL.EscapedPath. */
    fun escapedPath(): String {
        if (rawPath.isNotEmpty() && validEncoded(rawPath, EncodePath)) {
            val p = runCatching { unescape(rawPath, EncodePath) }.getOrNull()
            if (p == path) {
                return rawPath
            }
        }
        if (path == "*") {
            return "*"
        }
        return escape(path, EncodePath)
    }

    /** Go's URL.EscapedFragment. */
    fun escapedFragment(): String {
        if (rawFragment.isNotEmpty() && validEncoded(rawFragment, EncodeFragment)) {
            val f = runCatching { unescape(rawFragment, EncodeFragment) }.getOrNull()
            if (f == fragment) {
                return rawFragment
            }
        }
        return escape(fragment, EncodeFragment)
    }

    /** Go's URL.String. */
    override fun toString(): String {
        val buf = StringBuilder()
        if (scheme.isNotEmpty()) {
            buf.append(scheme).append(':')
        }
        if (opaque.isNotEmpty()) {
            buf.append(opaque)
        } else {
            val ui = user
            if (scheme.isNotEmpty() || host.isNotEmpty() || ui != null) {
                if (!(omitHost && host.isEmpty() && ui == null)) {
                    if (host.isNotEmpty() || path.isNotEmpty() || ui != null) {
                        buf.append("//")
                    }
                    if (ui != null) {
                        buf.append(ui).append('@')
                    }
                    if (host.isNotEmpty()) {
                        buf.append(escape(host, EncodeHost))
                    }
                }
            }
            var p = escapedPath()
            if (omitHost && host.isEmpty() && ui == null && p.startsWith("//")) {
                buf.append("%2F")
                p = p.substring(1)
            }
            if (p.isNotEmpty() && p[0] != '/' && host.isNotEmpty()) {
                buf.append('/')
            }
            if (buf.isEmpty() && p.substringBefore('/').contains(':')) {
                buf.append("./")
            }
            buf.append(p)
        }
        if (forceQuery || rawQuery.isNotEmpty()) {
            buf.append('?').append(rawQuery)
        }
        if (fragment.isNotEmpty()) {
            buf.append('#').append(escapedFragment())
        }
        return buf.toString()
    }

    private fun setPath(p: String) {
        val decoded = unescape(p, EncodePath)
        path = decoded
        rawPath = if (p == escape(decoded, EncodePath)) { "" } else { p }
    }

    private fun setFragment(f: String) {
        val decoded = unescape(f, EncodeFragment)
        fragment = decoded
        rawFragment = if (f == escape(decoded, EncodeFragment)) { "" } else { f }
    }

    companion object {
        internal const val EncodePath = 1
        internal const val EncodePathSegment = 2
        internal const val EncodeHost = 4
        internal const val EncodeZone = 8
        internal const val EncodeUserPassword = 16
        internal const val EncodeQueryComponent = 32
        internal const val EncodeFragment = 64

        private const val UpperHex = "0123456789ABCDEF"
        private const val LowerHex = "0123456789abcdef"

        /** Go's url.Parse. */
        fun parse(rawUrl: String): GoUrl {
            val u = rawUrl.substringBefore('#')
            val url = try {
                parseWithoutFragment(u)
            } catch (e: GoUrlException) {
                throw GoUrlException("parse ${quote(u)}: ${e.message}", e)
            }
            val hash = rawUrl.indexOf('#')
            if (hash < 0 || hash == rawUrl.length - 1) {
                return url
            }
            try {
                url.setFragment(rawUrl.substring(hash + 1))
            } catch (e: GoUrlException) {
                throw GoUrlException("parse ${quote(rawUrl)}: ${e.message}", e)
            }
            return url
        }

        private fun parseWithoutFragment(rawUrl: String): GoUrl {
            if (rawUrl.any { it < ' ' || it == '\u007f' }) {
                throw GoUrlException("net/url: invalid control character in URL")
            }
            val url = GoUrl()
            if (rawUrl == "*") {
                url.path = "*"
                return url
            }
            val (scheme, afterScheme) = getScheme(rawUrl)
            url.scheme = scheme.lowercase()
            var rest = afterScheme
            if (rest.endsWith("?") && rest.count { it == '?' } == 1) {
                url.forceQuery = true
                rest = rest.substring(0, rest.length - 1)
            } else {
                val q = rest.indexOf('?')
                if (q >= 0) {
                    url.rawQuery = rest.substring(q + 1)
                    rest = rest.substring(0, q)
                }
            }
            if (!rest.startsWith("/")) {
                if (url.scheme.isNotEmpty()) {
                    url.opaque = rest
                    return url
                }
                if (rest.substringBefore('/').contains(':')) {
                    throw GoUrlException("first path segment in URL cannot contain colon")
                }
            }
            if ((url.scheme.isNotEmpty() || !rest.startsWith("///")) && rest.startsWith("//")) {
                var authority = rest.substring(2)
                rest = ""
                val slash = authority.indexOf('/')
                if (slash >= 0) {
                    rest = authority.substring(slash)
                    authority = authority.substring(0, slash)
                }
                parseAuthority(url, authority)
            } else if (url.scheme.isNotEmpty() && rest.startsWith("/")) {
                url.omitHost = true
            }
            url.setPath(rest)
            return url
        }

        private fun getScheme(rawUrl: String): Pair<String, String> {
            for (i in rawUrl.indices) {
                val c = rawUrl[i]
                when {
                    c in 'a'..'z' || c in 'A'..'Z' -> {}
                    c in '0'..'9' || c == '+' || c == '-' || c == '.' -> {
                        if (i == 0) {
                            return "" to rawUrl
                        }
                    }
                    c == ':' -> {
                        if (i == 0) {
                            throw GoUrlException("missing protocol scheme")
                        }
                        return rawUrl.substring(0, i) to rawUrl.substring(i + 1)
                    }
                    else -> {
                        return "" to rawUrl
                    }
                }
            }
            return "" to rawUrl
        }

        private fun parseAuthority(url: GoUrl, authority: String) {
            val at = authority.lastIndexOf('@')
            url.host = parseHost(url.scheme, if (at < 0) { authority } else { authority.substring(at + 1) })
            if (at < 0) {
                return
            }
            val userinfo = authority.substring(0, at)
            if (!validUserinfo(userinfo)) {
                throw GoUrlException("net/url: invalid userinfo")
            }
            val colon = userinfo.indexOf(':')
            url.user = if (colon < 0) {
                GoUserinfo(unescape(userinfo, EncodeUserPassword), null)
            } else {
                GoUserinfo(
                    unescape(userinfo.substring(0, colon), EncodeUserPassword),
                    unescape(userinfo.substring(colon + 1), EncodeUserPassword),
                )
            }
        }

        private fun parseHost(scheme: String, host: String): String {
            val openBracket = host.lastIndexOf('[')
            if (openBracket > 0) {
                throw GoUrlException("invalid IP-literal")
            } else if (openBracket == 0) {
                val closeBracket = host.lastIndexOf(']')
                if (closeBracket < 0) {
                    throw GoUrlException("missing ']' in host")
                }
                val colonPort = host.substring(closeBracket + 1)
                if (!validOptionalPort(colonPort)) {
                    throw GoUrlException("invalid port ${quote(colonPort)} after host")
                }
                val unescapedColonPort = unescape(colonPort, EncodeHost)
                val hostname = host.substring(1, closeBracket)
                val zone = hostname.indexOf("%25")
                val unescapedHostname = if (zone >= 0) {
                    unescape(hostname.substring(0, zone), EncodeHost) + unescape(hostname.substring(zone), EncodeZone)
                } else {
                    unescape(hostname, EncodeHost)
                }
                checkIpv6(unescapedHostname)
                return "[$unescapedHostname]$unescapedColonPort"
            } else {
                val i = host.indexOf(':')
                if (i != -1) {
                    val lastColon = host.lastIndexOf(':')
                    // Go 1.26 and later reject more than one colon in an http or https host.
                    val portStart = if (lastColon != i && scheme != "http" && scheme != "https") { lastColon } else { i }
                    val colonPort = host.substring(portStart)
                    if (!validOptionalPort(colonPort)) {
                        throw GoUrlException("invalid port ${quote(colonPort)} after host")
                    }
                }
            }
            return unescape(host, EncodeHost)
        }

        /** A rough netip.ParseAddr for the inside of brackets: an IPv6 address, optionally with a zone. */
        private fun checkIpv6(s: String) {
            val addr = s.substringBefore('%')
            val ipv6 = addr.contains(':') && addr.all { it.isHexDigit() || it == ':' || it == '.' }
            if (!ipv6) {
                throw GoUrlException(if (addr.contains('.') && !addr.contains(':')) { "invalid IP-literal" } else {
                    "invalid host: ParseAddr(${quote(s)}): unable to parse IP"
                })
            }
        }

        private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

        private fun validOptionalPort(port: String): Boolean {
            if (port.isEmpty()) {
                return true
            }
            if (port[0] != ':') {
                return false
            }
            return port.substring(1).all { it in '0'..'9' }
        }

        private fun validUserinfo(s: String): Boolean = s.all {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "-._:~!$&'()*+,;=%@"
        }

        private fun validEncoded(s: String, mode: Int): Boolean = s.all { c ->
            c in "!$&'()*+,;=:@[]%" || !shouldEscape(c.code, mode)
        }

        private fun splitHostPort(hostPort: String): Pair<String, String> {
            var host = hostPort
            var port = ""
            val colon = host.lastIndexOf(':')
            if (colon != -1 && validOptionalPort(host.substring(colon))) {
                port = host.substring(colon + 1)
                host = host.substring(0, colon)
            }
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length - 1)
            }
            return host to port
        }

        /** Go's shouldEscape for byte [c]. */
        internal fun shouldEscape(c: Int, mode: Int): Boolean {
            if (c >= 0x80) {
                return true
            }
            val ch = c.toChar()
            if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                return false
            }
            if ((mode == EncodeHost || mode == EncodeZone) && ch in "!$&'()*+,;=:[]<>\"") {
                return false
            }
            when (ch) {
                '-', '_', '.', '~' -> {
                    return false
                }
                '$', '&', '+', ',', '/', ':', ';', '=', '?', '@' -> {
                    when (mode) {
                        EncodePath -> {
                            return ch == '?'
                        }
                        EncodePathSegment -> {
                            return ch == '/' || ch == ';' || ch == ',' || ch == '?'
                        }
                        EncodeUserPassword -> {
                            return ch == '@' || ch == '/' || ch == '?' || ch == ':'
                        }
                        EncodeQueryComponent -> {
                            return true
                        }
                        EncodeFragment -> {
                            return false
                        }
                        else -> {}
                    }
                }
                else -> {}
            }
            if (mode == EncodeFragment && ch in "!()*") {
                return false
            }
            return true
        }

        private fun isHex(c: Char): Boolean = c.isHexDigit()

        private fun unhex(c: Char): Int = c.digitToInt(16)

        /** Go's unescape; [s] may hold any characters, which stand for their UTF-8 bytes. */
        internal fun unescape(s: String, mode: Int): String {
            var n = 0
            var hasPlus = false
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '%' -> {
                        n++
                        if (i + 2 >= s.length || !isHex(s[i + 1]) || !isHex(s[i + 2])) {
                            val bad = s.substring(i).take(3)
                            throw GoUrlException("invalid URL escape ${quote(bad)}")
                        }
                        if (mode == EncodeHost && unhex(s[i + 1]) < 8 && s.substring(i, i + 3) != "%25") {
                            throw GoUrlException("invalid URL escape ${quote(s.substring(i, i + 3))}")
                        }
                        if (mode == EncodeZone) {
                            val v = unhex(s[i + 1]) * 16 + unhex(s[i + 2])
                            if (s.substring(i, i + 3) != "%25" && v != ' '.code && shouldEscape(v, EncodeHost)) {
                                throw GoUrlException("invalid URL escape ${quote(s.substring(i, i + 3))}")
                            }
                        }
                        i += 3
                    }
                    c == '+' -> {
                        hasPlus = mode == EncodeQueryComponent
                        i++
                    }
                    else -> {
                        if ((mode == EncodeHost || mode == EncodeZone) && c.code < 0x80 && shouldEscape(c.code, mode)) {
                            throw GoUrlException("invalid character ${quote(c.toString())} in host name")
                        }
                        i++
                    }
                }
            }
            if (n == 0 && !hasPlus) {
                return s
            }
            val out = ArrayList<Byte>(s.length)
            i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '%' -> {
                        out.add((unhex(s[i + 1]) * 16 + unhex(s[i + 2])).toByte())
                        i += 3
                    }
                    c == '+' -> {
                        out.add((if (mode == EncodeQueryComponent) { ' ' } else { '+' }).code.toByte())
                        i++
                    }
                    else -> {
                        val end = if (c.isHighSurrogate() && i + 1 < s.length) { i + 2 } else { i + 1 }
                        s.substring(i, end).encodeToByteArray().forEach { out.add(it) }
                        i = end
                    }
                }
            }
            return out.toByteArray().decodeToString()
        }

        /** Go's escape. */
        internal fun escape(s: String, mode: Int): String {
            val bytes = s.encodeToByteArray()
            if (bytes.none { shouldEscape(it.toInt() and 0xff, mode) }) {
                return s
            }
            val sb = StringBuilder(bytes.size * 3)
            for (b in bytes) {
                val c = b.toInt() and 0xff
                when {
                    c == ' '.code && mode == EncodeQueryComponent -> {
                        sb.append('+')
                    }
                    shouldEscape(c, mode) -> {
                        sb.append('%').append(UpperHex[c shr 4]).append(UpperHex[c and 15])
                    }
                    else -> {
                        sb.append(c.toChar())
                    }
                }
            }
            return sb.toString()
        }

        /** Go's strconv.Quote, for the characters that URLs hold. */
        internal fun quote(s: String): String = buildString {
            append('"')
            for (c in s) {
                when {
                    c == '"' || c == '\\' -> {
                        append('\\').append(c)
                    }
                    c == '\n' -> {
                        append("\\n")
                    }
                    c == '\t' -> {
                        append("\\t")
                    }
                    c == '\r' -> {
                        append("\\r")
                    }
                    c < ' ' || c == '\u007f' -> {
                        append("\\x").append(LowerHex[c.code shr 4]).append(LowerHex[c.code and 15])
                    }
                    else -> {
                        append(c)
                    }
                }
            }
            append('"')
        }
    }
}

/** Go's url.Userinfo; [password] is null when the URL has none. */
data class GoUserinfo(val username: String, val password: String?) {
    override fun toString(): String {
        val s = GoUrl.escape(username, GoUrl.EncodeUserPassword)
        return if (password != null) { s + ":" + GoUrl.escape(password, GoUrl.EncodeUserPassword) } else { s }
    }
}
