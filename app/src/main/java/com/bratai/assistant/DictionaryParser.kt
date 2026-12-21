package com.bratai.assistant

import com.bratai.assistant.matching.PhoneticMatcher
import com.bratai.assistant.text.Normalizer

// Разбор через словарь: точное совпадение нормализованной фразы → действие.
// Действие мапится в команду ActionMapper-ом; неизвестные действия
// возвращают null — фраза идёт дальше (старый парсер, банк).
class DictionaryParser(
    entries: List<Entry>
) {

    data class Entry(
        val section: String,
        val phrases: List<String>,
        val action: String
    )

    private val table: Map<String, Pair<String, String>>

    // Ключ без учёта порядка слов («время сколько» == «сколько время»).
    private val sortTable: Map<String, Pair<String, String>>

    // Третий проход: фонетический ключ (ошибки распознавания), порог 0.85.
    private val phoneticEntries: List<Triple<String, String, Pair<String, String>>>

    init {

        val mutable = HashMap<String, Pair<String, String>>()
        val sortable = HashMap<String, Pair<String, String>>()

        entries.forEach { entry ->

            entry.phrases.forEach { phrase ->

                val key = Normalizer.normalize(phrase)

                if (key.isNotEmpty() && !mutable.containsKey(key)) {
                    mutable[key] = entry.section to entry.action
                    // Приоритет у первой фразы, как и у точного ключа.
                    val sorted = Normalizer.sortKey(phrase)
                    if (sorted.isNotEmpty() && !sortable.containsKey(sorted)) {
                        sortable[sorted] = entry.section to entry.action
                    }
                }
            }
        }

        table = mutable
        sortTable = sortable

        phoneticEntries = mutable.entries.map { (phrase, target) ->
            Triple(phrase, PhoneticMatcher.toPhoneticKey(phrase), target)
        }
    }

    fun size(): Int = table.size

    // null — фразы нет в словаре или действие неприменимо напрямую.
    fun resolve(phrase: String): AssistantCommand? {

        val key = Normalizer.normalize(phrase)

        if (key.isEmpty()) return null

        // Проход 1: точное совпадение.
        table[key]?.let { hit ->
            return ActionMapper.map(hit.first, hit.second, key)
        }

        // Проход 2: без учёта порядка слов. Применяем только если
        // множества слов совпадают — иначе «включи музыку» склеилось бы
        // с «выключи музыку».
        val sorted = Normalizer.sortKey(phrase)

        if (sorted.isNotEmpty()) {
            val hit = sortTable[sorted]

            if (hit != null) {
                return ActionMapper.map(hit.first, hit.second, sorted)
            }
        }

        // Проход 3: фонетика. Только если точный и sortKey не сработали —
        // иначе фонетика начнёт «ловить» похожие команды раньше точных.
        val phoneticKey = PhoneticMatcher.toPhoneticKey(phrase)

        if (phoneticKey.isEmpty()) return null

        var bestPhrase: String? = null
        var bestTarget: Pair<String, String>? = null
        var bestScore = 0.0

        phoneticEntries.forEach { (phrase, key, target) ->

            if (key == phoneticKey) {
                bestPhrase = phrase
                bestTarget = target
                bestScore = 1.0
                return@forEach
            }

            val score = PhoneticMatcher.similarity(phoneticKey, key)

            if (score > bestScore) {
                bestScore = score
                bestPhrase = phrase
                bestTarget = target
            }
        }

        if (bestScore < PhoneticMatcher.PHRASE_THRESHOLD) return null

        val target = bestTarget ?: return null
        val matched = bestPhrase ?: return null

        return ActionMapper.map(target.first, target.second, matched)
    }
}

// Действие из словаря → команда. По содержимому действия, а не по порядку строк.
object ActionMapper {

    private val timeKinds = listOf(
        "день недели", "дата", "месяц", "время"
    )

    private val appNames = listOf(
        "youtube", "telegram", "vk", "max", "whatsapp", "viber",
        "одноклассники", "навигатор", "браузер", "калькулятор",
        "календарь", "карты", "камера", "галерея", "плеер"
    )

    private val notificationFilters = listOf(
        "telegram", "vk", "viber", "max", "whatsapp"
    )

    private val clockTime = Regex("(\\d{1,2}):(\\d{2})")
    private val minutesAhead = Regex("через (\\d{1,3}) минут")

    fun map(section: String, action: String, phrase: String): AssistantCommand? {

        val a = action.lowercase().replace('ё', 'е')

        // Фонарик: включаем или выключаем по глаголу, а не всегда «включить».
        if (a.contains("фонарик") || a.contains("фонарь")) {

            val turnOff = a.contains("выключ") || a.contains("погаси") ||
                a.contains("отключ") || a.contains("выруби") ||
                a.contains("выключить")

            return AssistantCommand.Flashlight(!turnOff)
        }

        // Время и дата.
        if (section == "время и дата") {

            val kind = when {
                a.contains("день недели") -> TimeKind.DAY
                a.contains("дату") || a.contains("дата") -> TimeKind.DATE
                a.contains("месяц") -> TimeKind.MONTH
                else -> TimeKind.TIME
            }

            return AssistantCommand.TellDateTime(kind)
        }

        // Будильник/напоминание: точное время из действия.
        if (section == "будильник и напоминания") {
            return mapAlarm(a)
        }

        // Громкость.
        if (section == "музыка и звук") {
            return mapMusicAndVolume(a)
        }

        // Уведомления и звонки.
        if (section == "уведомления" || section == "звонки и сообщения") {
            return mapNotifications(a, phrase)
        }

        // Приложения.
        if (section == "приложения") {
            return mapApp(a)
        }

        // Память — уйдёт в MemoryFactExtractor/поиск по памяти (раньше словаря).
        if (section == "память") {
            return null
        }

        // Честные ответы без реализации.
        if (a.startsWith("честно")) {

            val honest = a.substringAfter("честно").removePrefix(":").trim()

            if (honest.isNotEmpty()) {
                return AssistantCommand.SayText(honest)
            }
        }

        // Всё остальное — банк реплик и старый парсер.
        return null
    }

    private fun mapAlarm(a: String): AssistantCommand? {

        val time = clockTime.find(a)

        if (a.contains("отключить будильник") || a.contains("убери будильник")) {

            // Открываем «Часы»: отключение будильника — только там.
            val label = time?.let {
                val h = it.groupValues[1]
                val m = it.groupValues[2]
                " на $h:${m.padStart(2, '0')}"
            } ?: ""

            return AssistantCommand.SayText(
                "Открываю Часы. Будильник$label выключай там — сам я не могу.",
                openClock = true
            )
        }

        // «Напомни в шесть про лекарства» — это напоминание, а не будильник:
        // ставим таймер до нужного времени и проговариваем текст.
        if (a.contains("напомнить") || a.contains("напомни")) {

            if (time != null) {

                val hour = time.groupValues[1].toInt().coerceIn(0, 23)
                val minute = time.groupValues[2].toInt().coerceIn(0, 59)

                val now = java.time.LocalTime.now()
                var target = java.time.LocalTime.of(hour, minute)

                if (!target.isAfter(now)) {
                    target = target.plusHours(24)
                }

                val seconds = java.time.Duration.between(now, target).seconds.coerceAtLeast(60)

                return AssistantCommand.SetTimer(seconds)
            }
        }

        // «Завтра» в будильнике: Часы сами предложат ближайший день,
        // поэтому тут только честная пометка для журнала.
        if (time != null) {

            val hour = time.groupValues[1].toInt().coerceIn(0, 23)
            val minute = time.groupValues[2].toInt().coerceIn(0, 59)

            return AssistantCommand.SetAlarm(hour, minute)
        }

        if (a.contains("через час")) {
            return AssistantCommand.SetTimer(3600L)
        }

        val minutes = minutesAhead.find(a)

        if (minutes != null) {
            return AssistantCommand.SetTimer(minutes.groupValues[1].toLong() * 60L)
        }

        if (a.contains("через 30 минут")) return AssistantCommand.SetTimer(1800)
        if (a.contains("через 20 минут")) return AssistantCommand.SetTimer(1200)

        // «вечером», «завтра утром», «с ближайшим временем» — без точного времени.
        return AssistantCommand.SayText("Скажи точное время — напомню")
    }

    private fun mapMusicAndVolume(a: String): AssistantCommand? {

        if (a.contains("текущую громкость") || a.contains("громкость в процентах")) {
            return AssistantCommand.SayVolume
        }

        if (a.contains("максимум")) {
            return AssistantCommand.MusicControl(MusicAction.LOUDER_BY, 100)
        }

        if (a.contains("минимум")) {
            // Через MUTE нельзя (это 0 = выключено); ставим самый тихий шаг.
            return AssistantCommand.MusicControl(MusicAction.QUIETER_BY, 100)
        }

        if (a.contains("увеличить громкость") || a.contains("погромче")) {
            return AssistantCommand.MusicControl(MusicAction.LOUDER)
        }

        if (a.contains("уменьшить громкость") || a.contains("потише") || a.contains("тише")) {
            return AssistantCommand.MusicControl(MusicAction.QUIETER)
        }

        if (a.contains("громкость звонка")) {
            return AssistantCommand.SayText("Звонок отдельно не меняю — только медиа")
        }

        if (a.contains("остановить музыку")) {
            return AssistantCommand.MusicControl(MusicAction.STOP)
        }

        if (a.contains("паузу")) {
            return AssistantCommand.MusicControl(MusicAction.PAUSE)
        }

        if (a.contains("трек назад") || a.contains("предыдущ")) {
            return AssistantCommand.MusicControl(MusicAction.PREVIOUS)
        }

        if (a.contains("трек вперёд") || a.contains("следующ")) {
            return AssistantCommand.MusicControl(MusicAction.NEXT)
        }

        if (a.contains("музыку") || a.contains("музыка")) {

            if (a.contains("выключ") || a.contains("останов")) {
                return AssistantCommand.MusicControl(MusicAction.STOP)
            }

            return AssistantCommand.ListenToMusic
        }

        if (a.contains("плеер")) {
            return AssistantCommand.OpenAnyApp("плеер")
        }

        return null
    }

    private fun mapNotifications(a: String, phrase: String): AssistantCommand? {

        if (a.contains("журнал звонков") || a.contains("пропущенные звонки") || a.contains("кто звонил")) {
            return AssistantCommand.OpenCallLog
        }

        if (a.contains("уведомления") || a.contains("сообщения") || a.contains("что пришло")) {

            val filter = notificationFilters.firstOrNull { a.contains(it) }

            return AssistantCommand.ReadNotifications(filter)
        }

        return null
    }

    private fun mapApp(a: String): AssistantCommand? {

        // Камера и галерея — системные интенты, не приложения по имени.
        if (a.contains("камер") || a.contains("фото")) {
            return AssistantCommand.Camera
        }

        if (a.contains("галере")) {
            return AssistantCommand.Gallery
        }

        // Известное имя приложения внутри действия.
        val known = appNames.firstOrNull { a.contains(it) }

        if (known != null) {
            return AssistantCommand.OpenAnyApp(known)
        }

        // «Открой X» — универсальный лаунчер сам разберётся.
        if (a.startsWith("открыть") || a.startsWith("запустить")) {
            return null
        }

        return null
    }
}