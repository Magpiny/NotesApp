package com.magpiny.notafo.data.db

/**
 * Builds safe FTS4 `MATCH` expressions from raw user input.
 *
 * Raw input can't be passed to MATCH directly: characters such as `"`, `-`, `*`, `(` or the
 * keywords `AND`/`OR`/`NOT`/`NEAR` are FTS operators and either change the meaning of the query
 * or throw `SQLiteException: malformed MATCH expression`.
 */
object FtsQuery {

    private val tokenSeparator = Regex("[^\\p{L}\\p{N}]+")

    // Hiragana/Katakana, CJK Ext-A, CJK Unified, Hangul Jamo/Syllables, CJK Compatibility.
    private val cjkCharacters = Regex("[\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\u1100-\\u11FF\\uAC00-\\uD7AF\\uF900-\\uFAFF]")

    /**
     * FTS4's default `simple` tokenizer splits on whitespace/punctuation only, so text in
     * scripts that don't use spaces (CJK) is indexed as one long token. Those queries must
     * fall back to substring (`LIKE`) search.
     */
    fun requiresSubstringSearch(raw: String): Boolean = cjkCharacters.containsMatchIn(raw)

    /**
     * Returns a MATCH expression where every token is a quoted prefix query, implicitly AND-ed:
     * `buy milk!` -> `"buy*" "milk*"`. Returns `null` if the input has no searchable tokens.
     */
    fun build(raw: String): String? = raw
        .split(tokenSeparator)
        .filter { it.isNotBlank() }
        .joinToString(" ") { token -> "\"$token*\"" }
        .ifBlank { null }
}
