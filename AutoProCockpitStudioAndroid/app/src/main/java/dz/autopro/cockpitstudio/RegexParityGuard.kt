package dz.autopro.cockpitstudio

object RegexParityGuard {

    private val PLACEHOLDER_REGEX = Regex("""%(?:\d+\$)?[+\-# 0,(]*\d*(?:\.\d+)?[sdifxXcoeEgGaAbBhHn%]|\{\d+\}|\$\{[^}]+\}""")
    private val ESCAPE_REGEX = Regex("""\\[nt'"\\]""")
    private val TAG_REGEX = Regex("""</?[a-zA-Z0-9_-]+(?:\s+[^>]*)?/?>""")
    private val CJK_REGEX = Regex("""[\u4E00-\u9FFF\u3400-\u4DBF]""")
    private val TECH_SKIP_REGEX = Regex("""^(https?://|com\.|cn\.|org\.|android\.|/system/|/vendor/|#[0-9a-fA-F]{6,8}$|[A-Z0-9_]{3,}$)""")

    fun containsCjk(text: String): Boolean = CJK_REGEX.containsMatchIn(text)

    fun shouldSkip(source: String): Boolean {
        val trimmed = source.trim()
        if (trimmed.isEmpty()) return true
        if (TECH_SKIP_REGEX.matches(trimmed)) return true
        return !containsCjk(trimmed)
    }

    fun sanitizeTranslation(text: String): String {
        // Remplace l'apostrophe ASCII par l'apostrophe typographique pour éviter toute corruption XML/Shell
        return text.replace("'", "\u2019")
    }

    fun verifyParity(source: String, target: String): Pair<Boolean, String> {
        val srcPh = PLACEHOLDER_REGEX.findAll(source).map { it.value }.toList()
        val dstPh = PLACEHOLDER_REGEX.findAll(target).map { it.value }.toList()
        if (srcPh != dstPh) {
            return false to "Placeholders différents: $srcPh != $dstPh"
        }

        val srcEsc = ESCAPE_REGEX.findAll(source).map { it.value }.toList()
        val dstEsc = ESCAPE_REGEX.findAll(target).map { it.value }.toList()
        if (srcEsc != dstEsc) {
            return false to "Séquences d'échappement différentes: $srcEsc != $dstEsc"
        }

        val srcTags = TAG_REGEX.findAll(source).map { it.value }.toList()
        val dstTags = TAG_REGEX.findAll(target).map { it.value }.toList()
        if (srcTags != dstTags) {
            return false to "Balises XML/HTML différentes: $srcTags != $dstTags"
        }

        val srcNewlines = source.count { it == '\n' }
        val dstNewlines = target.count { it == '\n' }
        if (srcNewlines != dstNewlines) {
            return false to "Sauts de ligne (\\n) différents: $srcNewlines != $dstNewlines"
        }

        return true to "OK"
    }
}
