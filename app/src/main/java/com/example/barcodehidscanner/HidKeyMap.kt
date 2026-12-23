package com.example.barcodehidscanner

/**
 * Mapeo de caracteres ASCII a códigos de tecla HID (USB/Bluetooth Keyboard Usage Page 0x07).
 * Basado en la distribución estándar US QWERTY.
 *
 * Cada entrada devuelve un par (modifier, keyCode):
 * - modifier: bitmask de teclas modificadoras (0x02 = Left Shift, 0x00 = ninguna)
 * - keyCode: código de tecla HID (0x04..0x38)
 */
object HidKeyMap {

    const val MODIFIER_NONE: Byte = 0x00
    const val MODIFIER_LEFT_SHIFT: Byte = 0x02

    const val KEY_ENTER: Byte = 0x28

    /**
     * Convierte un carácter individual a su representación HID.
     * Retorna null si el carácter no tiene mapeo ASCII estándar.
     */
    fun toHidKey(char: Char): Pair<Byte, Byte>? {
        return when (char) {
            // Letras minúsculas ('a' -> 0x04 ... 'z' -> 0x1D)
            in 'a'..'z' -> {
                val code = (0x04 + (char - 'a')).toByte()
                MODIFIER_NONE to code
            }
            // Letras mayúsculas (mismos códigos + Left Shift)
            in 'A'..'Z' -> {
                val code = (0x04 + (char - 'A')).toByte()
                MODIFIER_LEFT_SHIFT to code
            }
            // Dígitos ('1'..'9' -> 0x1E..0x26, '0' -> 0x27)
            in '1'..'9' -> {
                val code = (0x1E + (char - '1')).toByte()
                MODIFIER_NONE to code
            }
            '0' -> MODIFIER_NONE to 0x27

            // Teclas de control y espacio
            '\n', '\r' -> MODIFIER_NONE to KEY_ENTER
            '\t' -> MODIFIER_NONE to 0x2B
            ' ' -> MODIFIER_NONE to 0x2C

            // Símbolos comunes (muy útiles en códigos Code 128)
            '-' -> MODIFIER_NONE to 0x2D
            '_' -> MODIFIER_LEFT_SHIFT to 0x2D
            '=' -> MODIFIER_NONE to 0x2E
            '+' -> MODIFIER_LEFT_SHIFT to 0x2E
            '[' -> MODIFIER_NONE to 0x2F
            '{' -> MODIFIER_LEFT_SHIFT to 0x2F
            ']' -> MODIFIER_NONE to 0x30
            '}' -> MODIFIER_LEFT_SHIFT to 0x30
            '\\' -> MODIFIER_NONE to 0x31
            '|' -> MODIFIER_LEFT_SHIFT to 0x31
            ';' -> MODIFIER_NONE to 0x33
            ':' -> MODIFIER_LEFT_SHIFT to 0x33
            '\'' -> MODIFIER_NONE to 0x34
            '"' -> MODIFIER_LEFT_SHIFT to 0x34
            '`' -> MODIFIER_NONE to 0x35
            '~' -> MODIFIER_LEFT_SHIFT to 0x35
            ',' -> MODIFIER_NONE to 0x36
            '<' -> MODIFIER_LEFT_SHIFT to 0x36
            '.' -> MODIFIER_NONE to 0x37
            '>' -> MODIFIER_LEFT_SHIFT to 0x37
            '/' -> MODIFIER_NONE to 0x38
            '?' -> MODIFIER_LEFT_SHIFT to 0x38

            // Símbolos sobre fila numérica (US QWERTY)
            '!' -> MODIFIER_LEFT_SHIFT to 0x1E
            '@' -> MODIFIER_LEFT_SHIFT to 0x1F
            '#' -> MODIFIER_LEFT_SHIFT to 0x20
            '$' -> MODIFIER_LEFT_SHIFT to 0x21
            '%' -> MODIFIER_LEFT_SHIFT to 0x22
            '^' -> MODIFIER_LEFT_SHIFT to 0x23
            '&' -> MODIFIER_LEFT_SHIFT to 0x24
            '*' -> MODIFIER_LEFT_SHIFT to 0x25
            '(' -> MODIFIER_LEFT_SHIFT to 0x26
            ')' -> MODIFIER_LEFT_SHIFT to 0x27

            else -> null
        }
    }
}
