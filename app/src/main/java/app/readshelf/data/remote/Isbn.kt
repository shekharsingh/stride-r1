package app.readshelf.data.remote

/** ISBN helpers: clean scanned/typed values, validate, and convert between ISBN-10 and ISBN-13. */
object Isbn {
    fun clean(raw: String): String = raw.uppercase().filter { it.isDigit() || it == 'X' }

    fun isValid13(s: String): Boolean {
        if (s.length != 13 || !s.all { it.isDigit() }) return false
        val sum = s.take(12).mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum()
        return (10 - sum % 10) % 10 == s[12] - '0'
    }

    fun isValid10(s: String): Boolean {
        if (s.length != 10 || !s.take(9).all { it.isDigit() }) return false
        val check = s[9]
        if (!(check.isDigit() || check == 'X')) return false
        val sum = s.take(9).mapIndexed { i, c -> (c - '0') * (10 - i) }.sum() + if (check == 'X') 10 else check - '0'
        return sum % 11 == 0
    }

    fun to13(s10: String): String? {
        if (!isValid10(s10)) return null
        val base = "978" + s10.take(9)
        val sum = base.mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum()
        return base + ((10 - sum % 10) % 10)
    }

    fun to10(s13: String): String? {
        if (!isValid13(s13) || !s13.startsWith("978")) return null
        val core = s13.substring(3, 12)
        val sum = core.mapIndexed { i, c -> (c - '0') * (10 - i) }.sum()
        val check = (11 - sum % 11) % 11
        return core + if (check == 10) "X" else check.toString()
    }

    /** Pulls an ISBN out of a barcode/QR/OCR string. Returns ISBN-13 when possible. */
    fun extract(raw: String): String? {
        val c = clean(raw)
        Regex("97[89]\\d{10}").findAll(c).map { it.value }.firstOrNull { isValid13(it) }?.let { return it }
        if (c.length == 10 && isValid10(c)) return to13(c) ?: c
        Regex("\\d{9}[\\dX]").findAll(c).map { it.value }.firstOrNull { isValid10(it) }?.let { return to13(it) ?: it }
        return null
    }

    /** Typed text that is only an ISBN (allowing spaces/dashes). */
    fun looksLikeIsbn(text: String): Boolean {
        val t = text.trim()
        return t.isNotEmpty() && t.all { it.isDigit() || it in " -xX" } && extract(t) != null
    }
}
