package app.steadfast

object DomainMatcher {
    private val valid = Regex("[a-z0-9-]+(\\.[a-z0-9-]+)+")

    /** Turns "https://www.YouTube.com/watch?v=1" into "youtube.com"; null if it isn't a domain. */
    fun normalize(input: String): String? {
        val d = input.trim().lowercase()
            .removePrefix("http://").removePrefix("https://")
            .substringBefore('/').substringBefore('?').substringBefore(':')
            .removePrefix("www.").trimEnd('.')
        return if (valid.matches(d)) d else null
    }

    /** True if host is a blocked domain or any subdomain of one. */
    fun isBlocked(host: String, blocked: Set<String>): Boolean {
        var h = host.lowercase().trimEnd('.')
        while (true) {
            if (h in blocked) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }
}
