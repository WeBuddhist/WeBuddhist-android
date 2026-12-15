package org.pecha.app.core.l10n

/**
 * The part of ICU MessageFormat the app's strings use: `{name}` placeholders,
 * `{n, plural, =0 {…} one {…} other {…}}` with `#` and nested placeholders,
 * and `{x, select, a {…} other {…}}`.
 *
 * As in Flutter's gen-l10n (no `use-escaping`), an apostrophe is an ordinary
 * character, not ICU quoting. Numbers print as plain ASCII digits, as Flutter
 * does; screens that show Tibetan digits convert them ([toTibetanDigits]).
 *
 * Pure Kotlin: `android.icu.text.MessageFormat` needs API 24 and minSdk is 23.
 */
class MessageFormatException(message: String) : IllegalArgumentException(message)

object MessageFormat {
    /** Formats [message] in [language] (an app language tag). Throws [MessageFormatException] on a malformed message or a missing argument. */
    fun format(message: String, args: Map<String, Any>, language: String): String {
        val nodes = Parser(message).parseAll()
        return buildString { render(nodes, args, language, null, this) }
    }

    /** Whether [message] parses; for tests over every ARB. */
    fun parses(message: String): Boolean = try {
        Parser(message).parseAll()
        true
    } catch (_: MessageFormatException) {
        false
    }

    /** Placeholder and plural/select argument names used at the top level and in branches. */
    fun argumentNames(message: String): Set<String> {
        val names = mutableSetOf<String>()
        fun walk(nodes: List<Node>) {
            nodes.forEach { node ->
                when (node) {
                    is Node.Arg -> names += node.name
                    is Node.Choice -> {
                        names += node.name
                        node.branches.values.forEach(::walk)
                    }
                    else -> Unit
                }
            }
        }
        walk(Parser(message).parseAll())
        return names
    }

    private sealed interface Node {
        data class Text(val text: String) : Node
        data class Arg(val name: String) : Node
        data object Pound : Node
        data class Choice(val name: String, val plural: Boolean, val branches: Map<String, List<Node>>) : Node
    }

    private fun render(nodes: List<Node>, args: Map<String, Any>, language: String, pound: Any?, out: StringBuilder) {
        for (node in nodes) {
            when (node) {
                is Node.Text -> out.append(node.text)
                is Node.Pound -> out.append(pound?.let(::plain) ?: "#")
                is Node.Arg -> out.append(plain(args[node.name] ?: throw MessageFormatException("No value for {${node.name}}")))
                is Node.Choice -> {
                    val value = args[node.name] ?: throw MessageFormatException("No value for {${node.name}}")
                    val branch = if (node.plural) {
                        val n = (value as? Number) ?: plain(value).toDoubleOrNull() ?: throw MessageFormatException("{${node.name}} is not a number")
                        val exact = "=" + plain(n)
                        node.branches[exact]
                            ?: node.branches[PluralRules.category(language, n)]
                            ?: node.branches["other"]
                    } else {
                        node.branches[plain(value)] ?: node.branches["other"]
                    } ?: throw MessageFormatException("No branch for {${node.name}} = $value")
                    render(branch, args, language, if (node.plural) value else pound, out)
                }
            }
        }
    }

    /** `5`, not `5.0`; strings as they are. */
    private fun plain(value: Any): String = when (value) {
        is Double -> if (value % 1.0 == 0.0 && !value.isInfinite()) value.toLong().toString() else value.toString()
        is Float -> plain(value.toDouble())
        else -> value.toString()
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun parseAll(): List<Node> {
            val nodes = parseNodes(inBranch = false, inPlural = false)
            if (i < s.length) throw MessageFormatException("Unexpected '}' at $i")
            return nodes
        }

        /** Text and arguments up to the end, or up to a `}` closing the branch. */
        private fun parseNodes(inBranch: Boolean, inPlural: Boolean): List<Node> {
            val nodes = mutableListOf<Node>()
            val text = StringBuilder()
            fun flush() {
                if (text.isNotEmpty()) nodes += Node.Text(text.toString()).also { text.clear() }
            }
            while (i < s.length) {
                when (val c = s[i]) {
                    '{' -> {
                        flush()
                        nodes += parseArgument()
                    }
                    '}' -> {
                        if (!inBranch) throw MessageFormatException("Unexpected '}' at $i")
                        break
                    }
                    '#' -> {
                        if (inPlural) {
                            flush()
                            nodes += Node.Pound
                        } else {
                            text.append(c)
                        }
                        i++
                    }
                    else -> {
                        text.append(c)
                        i++
                    }
                }
            }
            flush()
            return nodes
        }

        private fun parseArgument(): Node {
            expect('{')
            skipSpace()
            val name = identifier()
            skipSpace()
            if (peek() == '}') {
                i++
                return Node.Arg(name)
            }
            expect(',')
            skipSpace()
            val kind = identifier()
            skipSpace()
            expect(',')
            val plural = when (kind) {
                "plural" -> true
                "select" -> false
                else -> throw MessageFormatException("Unsupported argument type '$kind'")
            }
            val branches = linkedMapOf<String, List<Node>>()
            while (true) {
                skipSpace()
                if (peek() == '}') {
                    i++
                    break
                }
                val selector = selector()
                skipSpace()
                expect('{')
                branches[selector] = parseNodes(inBranch = true, inPlural = plural)
                expect('}')
            }
            if ("other" !in branches) throw MessageFormatException("{$name, $kind} has no 'other' branch")
            return Node.Choice(name, plural, branches)
        }

        private fun selector(): String {
            val start = i
            if (peek() == '=') i++
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-' || s[i] == '.')) i++
            if (i == start) throw MessageFormatException("Expected a branch name at $i")
            return s.substring(start, i)
        }

        private fun identifier(): String {
            val start = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
            if (i == start) throw MessageFormatException("Expected a name at $i")
            return s.substring(start, i)
        }

        private fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun peek(): Char? = s.getOrNull(i)

        private fun expect(c: Char) {
            if (peek() != c) throw MessageFormatException("Expected '$c' at $i")
            i++
        }
    }
}

/**
 * CLDR cardinal plural categories for the app's 13 languages, for whole
 * numbers (every plural argument in the ARBs is an int). Hand-written because
 * `android.icu.text.PluralRules` needs API 24.
 */
object PluralRules {
    fun category(language: String, n: Number): String {
        val whole = n.toDouble().let { if (it % 1.0 == 0.0) it.toLong() else null }
        return when (language.substringBefore('-').substringBefore('_').lowercase()) {
            // one: i = 1 and v = 0
            "en", "it" -> if (whole == 1L) "one" else "other"
            // one: n = 1
            "mr", "ne", "mn" -> if (whole == 1L) "one" else "other"
            // one: i = 0 or n = 1
            "hi" -> if (whole == 0L || whole == 1L) "one" else "other"
            // one: n = 0,1 or i = 0 and f = 1
            "si" -> if (whole == 0L || whole == 1L) "one" else "other"
            // no plural forms: bo, zh (both scripts), th, my, vi
            else -> "other"
        }
    }
}
