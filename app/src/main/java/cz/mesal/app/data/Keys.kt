package cz.mesal.app.data

import java.text.Normalizer

/** Normalizace hodnot, aby „Petr Novák“, „petr novak“ i „PETR NOVÁK“ vedly na stejný klíč. */
object Keys {
    fun name(raw: String): String =
        Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("\\s+"), " ")

    fun email(raw: String): String = raw.trim().lowercase()

    /** Posledních 9 číslic – v ČR/SK to je číslo bez předvolby, takže +420 777… i 777… se spárují. */
    fun phone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 9) digits.takeLast(9) else digits
    }
}
