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

    // Litery: najpierw polski znak, potem symbol (wszystko pod przytrzymaniem).
    // Skojarzenia: m=minus, p=plus, r=równa się, x=razy, d=dzielenie, o=procent,
    // k/l = nawiasy, v/b = mniejsze/większe.
    private val Q = c("q"); private val W = c("w"); private val E = c("e", "ę"); private val R = c("r", "=")
    private val T = c("t"); private val Y = c("y"); private val U = c("u"); private val I = c("i")
    private val O = c("o", "ó", "%"); private val P = c("p", "+")
    private val A = c("a", "ą"); private val S = c("s", "ś"); private val D = c("d", "/", "÷", ":")
    private val F = c("f"); private val G = c("g"); private val H = c("h"); private val J = c("j")
    private val K = c("k", "("); private val L = c("l", "ł", ")")
    private val Z = c("z", "ż", "ź"); private val X = c("x", "*", "×"); private val C = c("c", "ć")
    private val V = c("v", "<"); private val B = c("b", ">"); private val N = c("n", "ń")
    private val M = c("m", "-", "_")

    private val bottomRow: List<Key> = listOf(
        Key(KeyCode.NUMBERS, "123", weight = 1.3f),
        c(",", "?", "!", "'", "\"", "-", "@"),
        Key(KeyCode.SPACE, weight = 4.6f),
        c(".", "?", "!", ":", ";", "-", "/"),
        Key(KeyCode.MIC, weight = 1.4f),
        Key(KeyCode.ENTER, weight = 1.6f),
    )

    /** Wersja 2: litery w 4 rzędach (7/7/7/5) – szersze klawisze, kolejność QWERTY. */
    val lettersFourRows: List<List<Key>> = listOf(
        listOf(Q, W, E, R, T, Y, U),
        listOf(I, O, P, A, S, D, F),
        listOf(G, H, J, K, L, Z, X),
        listOf(
            Key(KeyCode.SHIFT, weight = 1.5f),
            C, V, B, N, M,
            Key(KeyCode.BACKSPACE, weight = 1.5f),
        ),
        bottomRow,
    )

    /** Wersja 1: klasyczne 3 rzędy liter. */
    val letters: List<List<Key>> = listOf(
        listOf(Q, W, E, R, T, Y, U, I, O, P),
        listOf(
            Key(KeyCode.SPACER, weight = 0.5f),
            A, S, D, F, G, H, J, K, L,
            Key(KeyCode.SPACER, weight = 0.5f),
        ),
        listOf(
            Key(KeyCode.SHIFT, weight = 1.5f),
            Z, X, C, V, B, N, M,
            Key(KeyCode.BACKSPACE, weight = 1.5f),
        ),
        bottomRow,
    )
}
