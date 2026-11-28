package pl.klawiatura

enum class KeyCode { CHAR, SHIFT, BACKSPACE, ENTER, SPACE, NUMBERS, MIC, CLIPBOARD, SPACER }

enum class ShiftState { OFF, ONCE, LOCKED }

data class Key(
    val code: KeyCode,
    val text: String = "",
    /** Znaki dostępne pod długim przytrzymaniem. */
    val popup: List<String> = emptyList(),
    val weight: Float = 1f,
) {
    val repeatable: Boolean get() = code == KeyCode.BACKSPACE
    val isFunction: Boolean get() = code != KeyCode.CHAR && code != KeyCode.SPACE
}

object Layouts {
    private fun c(t: String, vararg popup: String) = Key(KeyCode.CHAR, t, popup.toList())

    val numbers: List<Key> = listOf(
        c("1", "!"), c("2", "@"), c("3", "#"), c("4", "%"), c("5", "&"),
        c("6", "+"), c("7", "="), c("8", "*"), c("9", "("), c("0", ")"),
    )

    private val bottomRow: List<Key> = listOf(
        Key(KeyCode.NUMBERS, "123", weight = 1.3f),
        Key(KeyCode.CLIPBOARD, weight = 1.2f),
        c(",", "?", "!", "'", "\"", "-", "@"),
        Key(KeyCode.SPACE, weight = 3.6f),
        c(".", "?", "!", ":", ";", "-", "/"),
        Key(KeyCode.MIC, weight = 1.4f),
        Key(KeyCode.ENTER, weight = 1.6f),
    )

    /** Wersja 2: litery w 4 rzędach (7/7/7/5) – szersze klawisze, kolejność QWERTY. */
    val lettersFourRows: List<List<Key>> = listOf(
        listOf(c("q"), c("w"), c("e", "ę"), c("r"), c("t"), c("y"), c("u")),
        listOf(c("i"), c("o", "ó"), c("p"), c("a", "ą"), c("s", "ś"), c("d"), c("f")),
        listOf(c("g"), c("h"), c("j"), c("k"), c("l", "ł"), c("z", "ż", "ź"), c("x")),
        listOf(
            Key(KeyCode.SHIFT, weight = 1.5f),
            c("c", "ć"), c("v"), c("b"), c("n", "ń"), c("m"),
            Key(KeyCode.BACKSPACE, weight = 1.5f),
        ),
        bottomRow,
    )

    /** Wersja 1: klasyczne 3 rzędy liter. */
    val letters: List<List<Key>> = listOf(
        listOf(
            c("q"), c("w"), c("e", "ę"), c("r"), c("t"),
            c("y"), c("u"), c("i"), c("o", "ó"), c("p"),
        ),
        listOf(
            Key(KeyCode.SPACER, weight = 0.5f),
            c("a", "ą"), c("s", "ś"), c("d"), c("f"), c("g"),
            c("h"), c("j"), c("k"), c("l", "ł"),
            Key(KeyCode.SPACER, weight = 0.5f),
        ),
        listOf(
            Key(KeyCode.SHIFT, weight = 1.5f),
            c("z", "ż", "ź"), c("x"), c("c", "ć"), c("v"), c("b"), c("n", "ń"), c("m"),
            Key(KeyCode.BACKSPACE, weight = 1.5f),
        ),
        bottomRow,
    )
}
