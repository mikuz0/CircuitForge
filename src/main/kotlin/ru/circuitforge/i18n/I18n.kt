package ru.circuitforge.i18n

import java.io.InputStreamReader
import java.util.*

/**
 * Система локализации приложения.
 * Поддерживает EN и RU языки с сохранением в настройках.
 */
object I18n {
    enum class LocaleType(val code: String, val displayName: String) {
        EN("EN", "English"),
        RU("RU", "Русский"),
    }

    @Volatile private var currentLocale: LocaleType = LocaleType.EN
    private var bundle: ResourceBundle? = null

    fun load(locale: LocaleType) {
        currentLocale = locale
        bundle =
            if (locale == LocaleType.RU) {
                // Читаем RU как UTF-8, т.к. ResourceBundle по умолчанию ISO-8859-1
                val stream =
                    I18n::class.java.classLoader?.getResourceAsStream("messages_ru.properties")
                        ?: throw IllegalStateException("messages_ru.properties not found")
                val reader = InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)
                java.util.PropertyResourceBundle(reader)
            } else {
                // EN использует Unicode-escape (\uXXXX) — стандартный формат properties
                ResourceBundle.getBundle("messages", Locale.ROOT)
            }
    }

    fun getCurrentLocale(): LocaleType = currentLocale

    /**
     * Перевод строки по ключу с поддержкой аргументов.
     * @param key ключ в .properties файле
     * @param args аргументы для форматирования ({0}, {1}, ...)
     */
    fun tr(
        key: String,
        vararg args: Any,
    ): String {
        val pattern = bundle?.getString(key) ?: key
        return if (args.isEmpty()) {
            pattern
        } else {
            pattern.format(*args)
        }
    }

    /** Получить displayName текущего языка. */
    fun getCurrentDisplayName(): String = currentLocale.displayName

    /** Принудительно перезагружает Bundle текущего языка. */
    fun reload() {
        bundle = null
        load(currentLocale)
    }

    /** Инициализация по умолчанию (EN). */
    init {
        load(LocaleType.EN)
    }
}
