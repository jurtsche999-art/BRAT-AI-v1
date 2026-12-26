package com.bratai.assistant.action

import android.content.Context
import com.bratai.assistant.AppTarget
import com.bratai.assistant.MusicAction
import com.bratai.assistant.MusicController
import com.bratai.assistant.notifications.NotificationParser
import com.bratai.assistant.notifications.NotificationStore
import com.bratai.assistant.notifications.PhoneNotification
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// Исполнитель открытия приложений. Пакеты перечислены здесь —
// CommandParser остаётся без изменений.
class AppExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "app"

    override fun canExecute(action: Action): Boolean {
        return action is Action.OpenApp
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.OpenApp) return ExecutionResult.NOT_HANDLED

        val packages = packagesFor(action.target)
        val appName = displayNameFor(action.target)

        for (packageName in packages) {

            val launchIntent =
                context.packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent != null) {

                try {
                    context.startActivity(launchIntent)

                    // Открываем молча: статус в UI, без озвучки —
                    // иначе эхо собственных слов запускает болтовню.
                    return ExecutionResult(
                        spoken = "",
                        status = "Открыл $appName",
                        handled = true
                    )

                } catch (e: Exception) {
                    // Проверяем следующий вариант.
                }
            }
        }

        return ExecutionResult(
            spoken = "$appName не установлен или недоступен",
            status = "$appName не найден",
            handled = true
        )
    }

    private fun packagesFor(target: AppTarget): List<String> {

        return when (target) {

            AppTarget.TELEGRAM -> listOf(
                "org.telegram.messenger",
                "org.thunderdog.challegram"
            )

            AppTarget.SPOTIFY -> listOf("com.spotify.music")

            AppTarget.TIKTOK -> listOf("com.zhiliaoapp.musically")
        }
    }

    private fun displayNameFor(target: AppTarget): String {

        return when (target) {

            AppTarget.TELEGRAM -> "Telegram"
            AppTarget.SPOTIFY -> "Spotify"
            AppTarget.TIKTOK -> "TikTok"
        }
    }
}

// Исполнитель управления музыкой: медиа-ключи через MusicController.
class MusicExecutor(
    private val controller: MusicController,
    private val volume: com.bratai.assistant.VolumeController
) : ActionExecutor {

    override val id = "music"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Music || action is Action.ListenToMusic
    }

    override fun execute(action: Action): ExecutionResult {

        return when (action) {

            is Action.ListenToMusic -> {

                controller.play()

                ExecutionResult(
                    spoken = "Давай послушаем музыку",
                    status = "Запускаю воспроизведение",
                    handled = true
                )
            }

            is Action.Music -> executeMusic(action)

            else -> ExecutionResult.NOT_HANDLED
        }
    }

    private fun executeMusic(action: Action.Music): ExecutionResult {

        val musicAction = action.action

        return when (musicAction) {

            MusicAction.LOUDER -> fromVolume(volume.change(+2))

            MusicAction.LOUDER_BY -> fromVolume(volume.change(action.steps))

            MusicAction.QUIETER -> fromVolume(volume.change(-2))

            MusicAction.QUIETER_BY -> fromVolume(volume.change(-action.steps))

            MusicAction.MUTE -> fromVolume(volume.mute())

            MusicAction.UNMUTE -> fromVolume(volume.unmute())

            MusicAction.PLAY,
            MusicAction.RESUME -> {
                controller.play()
                ExecutionResult(
                    spoken = "Отправляю команду воспроизведения",
                    status = "Команда отправлена: воспроизведение",
                    handled = true
                )
            }

            MusicAction.PAUSE -> {
                controller.pause()
                ExecutionResult(
                    spoken = "Отправляю команду паузы",
                    status = "Команда отправлена: пауза",
                    handled = true
                )
            }

            MusicAction.STOP -> {
                controller.stop()
                ExecutionResult(
                    spoken = "Хорошо, выключаю музыку",
                    status = "Музыка остановлена",
                    handled = true
                )
            }

            MusicAction.NEXT -> {
                controller.next()
                ExecutionResult(
                    spoken = "Переключаю на следующий трек",
                    status = "Команда отправлена: следующий трек",
                    handled = true
                )
            }

            MusicAction.PREVIOUS -> {
                controller.previous()
                ExecutionResult(
                    spoken = "Переключаю на предыдущий трек",
                    status = "Команда отправлена: предыдущий трек",
                    handled = true
                )
            }
        }
    }

    private fun fromVolume(result: com.bratai.assistant.VolumeController.Result): ExecutionResult {
        return ExecutionResult(
            spoken = result.spoken,
            status = result.status,
            handled = result.handled
        )
    }
}

// Исполнитель времени. Часы передаются снаружи, поэтому класс чистый
// и покрыт unit-тестами.
class TimeExecutor(
    private val clock: () -> LocalTime = { LocalTime.now() },
    private val date: () -> java.time.LocalDate = { java.time.LocalDate.now() }
) : ActionExecutor {

    override val id = "time"

    private val months = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря"
    )

    private val days = listOf(
        "понедельник", "вторник", "среда", "четверг",
        "пятница", "суббота", "воскресенье"
    )

    override fun canExecute(action: Action): Boolean {
        return action is Action.TellTime || action is Action.TellDateTime
    }

    override fun execute(action: Action): ExecutionResult {

        return when (action) {

            is Action.TellTime -> {

                val time = clock().format(DateTimeFormatter.ofPattern("HH:mm"))

                ExecutionResult("Сейчас $time", "Время: $time", true)
            }

            is Action.TellDateTime -> when (action.kind) {

                com.bratai.assistant.TimeKind.DATE -> {

                    val d = date()

                    val text = "${d.dayOfMonth} ${months[d.monthValue - 1]} ${d.year} года"

                    ExecutionResult("Сегодня $text", "Дата: $text", true)
                }

                com.bratai.assistant.TimeKind.DAY -> {

                    val text = days[date().dayOfWeek.value - 1]

                    ExecutionResult("Сегодня $text", "День: $text", true)
                }

                com.bratai.assistant.TimeKind.MONTH -> {

                    val d = date()

                    val text = months[d.monthValue - 1]

                    ExecutionResult("Сейчас $text", "Месяц: $text", true)
                }

                com.bratai.assistant.TimeKind.TIME -> {

                    val time = clock().format(DateTimeFormatter.ofPattern("HH:mm"))

                    ExecutionResult("Сейчас $time", "Время: $time", true)
                }
            }

            else -> ExecutionResult.NOT_HANDLED
        }
    }
}

// Исполнитель «повтори». Фразу берёт через колбэк — реестр не лезет в Activity.
class RepeatExecutor(
    private val lastPhrase: () -> String
) : ActionExecutor {

    override val id = "repeat"

    override fun canExecute(action: Action): Boolean {
        return action is Action.RepeatPrevious
    }

    override fun execute(action: Action): ExecutionResult {

        val phrase = lastPhrase()

        return if (phrase.isNotBlank()) {
            ExecutionResult(
                spoken = "Ты сказал: $phrase",
                status = "Повторил предыдущую фразу",
                handled = true
            )
        } else {
            ExecutionResult(
                spoken = "Пока нечего повторять",
                status = "Пока нечего повторять",
                handled = true
            )
        }
    }
}

// Исполнитель уточняющего вопроса: просто озвучивает текст вопроса.
class ClarifyExecutor : ActionExecutor {

    override val id = "clarify"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Clarify
    }

    override fun execute(action: Action): ExecutionResult {

        val question = (action as? Action.Clarify)?.question ?: ""

        return ExecutionResult(
            spoken = question,
            status = "Нужно уточнение",
            handled = true
        )
    }
}

// Исполнитель неизвестных команд: честно отвечает, что не умеет.
class UnknownExecutor : ActionExecutor {

    override val id = "unknown"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Unknown
    }

    override fun execute(action: Action): ExecutionResult {

        // Старая фраза «Пока я не умею… Я услышал: …» ушла из голоса:
        // MainActivity отвечает честными вариантами (кусок 13n).
        return ExecutionResult(
            spoken = "",
            status = "Команда не распознана",
            handled = false
        )
    }
}

// Универсальный лаунчер: «открой <что угодно>» — ищет среди всех
// установленных приложений по названию и пакету, с транслитерацией
// («макс» → MAX, «авито» → Avito). Даже если про приложение никто
// заранее не рассказывал.
class UniversalAppExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "open_any_app"

    override fun canExecute(action: Action): Boolean {
        return action is Action.OpenAnyApp
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.OpenAnyApp) return ExecutionResult.NOT_HANDLED

        val query = action.query

        if (query.isBlank()) {
            return ExecutionResult(
                spoken = "Какое приложение открыть?",
                status = "Пустое название",
                handled = true
            )
        }

        val manager = context.packageManager

        val installed = manager.getInstalledApplications(0)

        val candidates = ArrayList<Pair<String, String>>()

        installed.forEach { info ->

            // Только то, что реально запускается с иконки.
            val launchIntent = manager.getLaunchIntentForPackage(info.packageName)

            if (launchIntent != null) {
                val label = info.loadLabel(manager).toString()
                candidates.add(label to info.packageName)
            }
        }

        val match = AppMatcher.bestMatch(query, candidates)

        val notFound = "Не нашёл приложение $query на телефоне"

        if (match == null) {
            return ExecutionResult(
                spoken = notFound,
                status = "Приложение не найдено",
                handled = true
            )
        }

        val (label, packageName) = match

        val launchIntent = manager.getLaunchIntentForPackage(packageName)

        if (launchIntent == null) {
            return ExecutionResult(
                spoken = notFound,
                status = "Приложение не найдено",
                handled = true
            )
        }

        return try {
            context.startActivity(launchIntent)

            // Молча: приложение открывается, словами не комментируем.
            ExecutionResult(
                spoken = "",
                status = "Открыл $label",
                handled = true
            )
        } catch (e: Exception) {
            ExecutionResult(
                spoken = "$label не открывается",
                status = "Ошибка запуска",
                handled = true
            )
        }
    }
}

// Исполнитель будильника: системный интент AlarmClock, разрешений не нужно.
// Интент открывает приложение будильника — говорим «подтверди».
class SetAlarmExecutor(
    private val context: Context,
    private val log: (String) -> Unit = { }
) : ActionExecutor {

    override val id = "set_alarm"

    // Пакеты «Часов», которые реально встречаются на MIUI/POCO и AOSP.
    private val clockPackages = listOf(
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.miui.clock"
    )

    override fun canExecute(action: Action): Boolean {
        return action is Action.SetAlarm
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.SetAlarm) return ExecutionResult.NOT_HANDLED

        val time = "%02d:%02d".format(action.hour, action.minute)

        val manager = context.packageManager

        // 1. Стандартный интент — только если есть кто его обработает.
        val standard = android.content.Intent(
            android.provider.AlarmClock.ACTION_SET_ALARM
        ).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, action.hour)
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, action.minute)
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
        }

        // Без NEW_TASK из контекста приложения старт активности падает.
        standard.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

        val standardHandler = manager.queryIntentActivities(standard, 0).firstOrNull()

        if (standardHandler != null) {

            return try {
                context.startActivity(standard)

                log("set_alarm: ${standardHandler.activityInfo.packageName}")

                ExecutionResult(
                    spoken = "Ставлю будильник на $time",
                    status = "Будильник на $time",
                    handled = true
                )
            } catch (e: Exception) {

                val reason = e.message ?: e::class.simpleName ?: "неизвестно"

                log("set_alarm: ${standardHandler.activityInfo.packageName} — $reason")

                // Частая причина на MIUI: нет прав на точные будильники.
                val explanation = when {
                    reason.contains("permission", ignoreCase = true) ||
                        reason.contains("SecurityException", ignoreCase = true) ->
                        "Часы не дали поставить будильник — проверь разрешение на будильники"

                    reason.contains("ActivityNotFound", ignoreCase = true) ->
                        "Обработчик будильника не найден"

                    else -> "Будильник не поставился: $reason"
                }

                ExecutionResult(
                    spoken = explanation,
                    status = "Ошибка будильника",
                    handled = false
                )
            }
        }

        // 2. Явный интент в известные «Часы».
        for (pkg in clockPackages) {

            val explicit = android.content.Intent(
                android.provider.AlarmClock.ACTION_SET_ALARM
            ).apply {
                setPackage(pkg)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(android.provider.AlarmClock.EXTRA_HOUR, action.hour)
                putExtra(android.provider.AlarmClock.EXTRA_MINUTES, action.minute)
                putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
            }

            if (manager.resolveActivity(explicit, 0) != null) {

                try {

                    context.startActivity(explicit)

                    log("set_alarm: $pkg")

                    return ExecutionResult(
                        spoken = "Ставлю будильник на $time",
                        status = "Будильник на $time",
                        handled = true
                    )
                } catch (e: Exception) {
                    log("set_alarm: $pkg не сработал: ${e.message}")
                }
            }
        }

        // 3. Просто открыть «Часы», если они есть.
        val clockLaunch = clockPackages.firstNotNullOfOrNull { pkg ->
            manager.getLaunchIntentForPackage(pkg)
        }

        if (clockLaunch != null) {

            clockLaunch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

            try {
                context.startActivity(clockLaunch)

                log("set_alarm: открыл Часы")

                return ExecutionResult(
                    spoken = "Будильник на этом телефоне ставится в приложении Часы. Открыл его — поставь $time сам.",
                    status = "Открыл Часы",
                    handled = true
                )
            } catch (e: Exception) {
                log("set_alarm: Часы не открылись: ${e.message}")
            }
        }

        // 4. Ничего нет — честный ответ, без «не нашёл приложение будильника».
        return ExecutionResult(
            spoken = "Будильник на этом телефоне ставится в приложении Часы, но открыть его я не смог.",
            status = "Часы недоступны",
            handled = false
        )
    }
}

class SetTimerExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "set_timer"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SetTimer
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.SetTimer) return ExecutionResult.NOT_HANDLED

        val intent = android.content.Intent(
            android.provider.AlarmClock.ACTION_SET_TIMER
        ).apply {
            // Без NEW_TASK из контекста приложения активность не стартует
            // (та же ошибка, что была с будильником).
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(android.provider.AlarmClock.EXTRA_LENGTH, action.seconds.toInt())
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "БРАТ AI")
        }

        val human = if (action.seconds % 60 == 0L) {
            "${action.seconds / 60} ${pluralMinutes(action.seconds / 60)}"
        } else {
            "${action.seconds} секунд"
        }

        return try {
            context.startActivity(intent)

            ExecutionResult(
                spoken = "Запустил таймер на $human, подтверди",
                status = "Таймер на $human",
                handled = true
            )
        } catch (e: Exception) {

            val reason = e.message ?: e::class.simpleName ?: "неизвестно"

            ExecutionResult(
                spoken = "Таймер не запустился: $reason",
                status = "Ошибка таймера",
                handled = false
            )
        }
    }

    private fun pluralMinutes(count: Long): String {

        return when {
            count % 10L == 1L && count % 100L != 11L -> "минуту"
            count % 10L in 2..4 && count % 100L !in 12..14 -> "минуты"
            else -> "минут"
        }
    }
}

// Исполнитель «что мне пришло»: последние 5 уведомлений,
// с фильтром по приложению если задан.
class ReadNotificationsExecutor(
    private val store: NotificationStore,
    private val hasAccess: () -> Boolean
) : ActionExecutor {

    override val id = "read_notifications"

    override fun canExecute(action: Action): Boolean {
        return action is Action.ReadNotifications
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.ReadNotifications) return ExecutionResult.NOT_HANDLED

        if (!hasAccess()) {
            return ExecutionResult(
                spoken = "Я не вижу уведомлений — дай доступ в настройках",
                status = "Нет доступа к уведомлениям",
                handled = true
            )
        }

        val items = if (action.appFilter != null) {
            store.byPackage(action.appFilter, 5)
        } else {
            store.recent(5)
        }

        if (items.isEmpty()) {
            return ExecutionResult(
                spoken = "Уведомлений пока не было",
                status = "Уведомлений нет",
                handled = true
            )
        }

        val spoken = items.joinToString(". ") { item ->
            describe(item)
        }

        val status = "Показал ${items.size} уведомлений"

        return ExecutionResult(spoken, status, true)
    }

    private fun describe(item: PhoneNotification): String {

        val time = java.text.SimpleDateFormat(
            "HH:mm",
            java.util.Locale.getDefault()
        ).format(java.util.Date(item.timestamp))

        val body = if (item.text.isBlank()) item.title else {
            item.title + " — " + item.text
        }

        return "${item.appName}: $body, $time"
    }
}

// Исполнитель «что важного»: важное за 12 часов, не более 5,
// если больше — «слишком много, покажу три».
class SummarizeUnreadExecutor(
    private val store: NotificationStore,
    private val hasAccess: () -> Boolean,
    private val favoriteContacts: () -> List<String>,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) : ActionExecutor {

    companion object {
        const val WINDOW_MS = 12L * 60 * 60 * 1000
        const val MAX_SHOWN = 5
        const val FALLBACK_SHOWN = 3
    }

    override val id = "summarize_unread"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SummarizeUnread
    }

    override fun execute(action: Action): ExecutionResult {

        if (!hasAccess()) {
            return ExecutionResult(
                spoken = "Я не вижу уведомлений — дай доступ в настройках",
                status = "Нет доступа к уведомлениям",
                handled = true
            )
        }

        val since = nowMillis() - WINDOW_MS

        val important = store
            .recent(NotificationStore.LIMIT)
            .filter {
                it.timestamp >= since &&
                    NotificationParser.isImportant(it, favoriteContacts())
            }

        if (important.isEmpty()) {
            return ExecutionResult(
                spoken = "Важного ничего не было",
                status = "Важного нет",
                handled = true
            )
        }

        val tooMany = important.size > MAX_SHOWN

        val shown = if (tooMany) {
            important.take(FALLBACK_SHOWN)
        } else {
            important
        }

        val prefix = if (tooMany) "Слишком много, покажу три. " else ""

        val spoken = prefix + shown.joinToString(". ") { item ->
            describe(item)
        }

        return ExecutionResult(spoken, "Важных: ${important.size}", true)
    }

    private fun describe(item: PhoneNotification): String {

        val time = java.text.SimpleDateFormat(
            "HH:mm",
            java.util.Locale.getDefault()
        ).format(java.util.Date(item.timestamp))

        val body = if (item.text.isBlank()) item.title else {
            item.title + " — " + item.text
        }

        return "${item.appName}: $body, $time"
    }


}

// Честный текстовый ответ из словаря («честно: …»).
class SayTextExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "say_text"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SayText
    }

    override fun execute(action: Action): ExecutionResult {

        val say = action as Action.SayText

        val spoken = say.text.replaceFirstChar { it.uppercase() } + "."

        // Если ответ обещает открыть «Часы» — открываем их.
        if (say.openClock) {

            val clock = listOf(
                "com.android.deskclock",
                "com.google.android.deskclock",
                "com.miui.clock"
            ).firstNotNullOfOrNull { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)
            }

            if (clock != null) {
                clock.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

                try {
                    context.startActivity(clock)
                } catch (e: Exception) {
                    android.util.Log.w("BRAT", "Часы не открылись: ${e.message}")
                }
            }
        }

        return ExecutionResult(spoken, "Честный ответ", true)
    }
}

class SayVolumeExecutor(
    private val volume: com.bratai.assistant.VolumeController
) : ActionExecutor {

    override val id = "say_volume"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SayVolume
    }

    override fun execute(action: Action): ExecutionResult {

        val percent = volume.currentPercent()

        return ExecutionResult(
            spoken = "Громкость $percent%.",
            status = "Громкость $percent%",
            handled = true
        )
    }
}

// Фонарик: честно, без гарантий на всех прошивках.
class FlashlightExecutor(private val context: Context) : ActionExecutor {

    override val id = "flashlight"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Flashlight
    }

    override fun execute(action: Action): ExecutionResult {

        val on = (action as Action.Flashlight).on

        return try {

            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE)
                as android.hardware.camera2.CameraManager

            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                ExecutionResult("Фонарика на этом телефоне нет", "Нет вспышки", false)
            } else {
                cameraManager.setTorchMode(cameraId, on)

                ExecutionResult(
                    spoken = if (on) "Фонарик включён." else "Фонарик выключен.",
                    status = if (on) "Фонарик включён" else "Фонарик выключен",
                    handled = true
                )
            }
        } catch (e: Exception) {
            ExecutionResult("Фонарик не включился", "Ошибка фонарика", false)
        }
    }
}

// Системные интенты: камера, галерея, журнал звонков.
class IntentExecutor(private val context: Context) : ActionExecutor {

    override val id = "intents"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Camera || action is Action.Gallery || action is Action.OpenCallLog
    }

    override fun execute(action: Action): ExecutionResult {

        val (intent, label) = when (action) {

            is Action.Camera -> android.content.Intent(
                android.provider.MediaStore.ACTION_IMAGE_CAPTURE
            ) to "Камера"

            is Action.Gallery -> android.content.Intent(
                android.content.Intent.ACTION_VIEW
            ).apply {
                setDataAndType(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    "image/*"
                )
            } to "Галерея"

            is Action.OpenCallLog -> android.content.Intent(
                android.content.Intent.ACTION_VIEW
            ).apply {
                data = android.provider.CallLog.Calls.CONTENT_URI
            } to "Журнал звонков"

            else -> return ExecutionResult.NOT_HANDLED
        }

        return try {

            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)

            ExecutionResult("", "Открыл $label", true)
        } catch (e: Exception) {
            ExecutionResult("$label не открывается", "Ошибка запуска", false)
        }
    }
}

// Поиск в интернете: браузер по умолчанию (Chrome) с готовым запросом.
class WebSearchExecutor(private val context: Context) : ActionExecutor {

    override val id = "web_search"

    override fun canExecute(action: Action): Boolean {
        return action is Action.WebSearch
    }

    override fun execute(action: Action): ExecutionResult {

        val query = (action as Action.WebSearch).query

        return try {

            val url = "https://ya.ru/search/?text=" +
                java.net.URLEncoder.encode(query, "UTF-8")

            val browser = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(url)
            )

            browser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

            if (browser.resolveActivity(context.packageManager) != null) {
                context.startActivity(browser)
            } else {

                val webSearch = android.content.Intent(
                    android.content.Intent.ACTION_WEB_SEARCH
                )

                webSearch.putExtra(android.app.SearchManager.QUERY, query)
                context.startActivity(webSearch)
            }

            ExecutionResult(
                spoken = "Открыл поиск.",
                status = "Открыл поиск",
                handled = true
            )
        } catch (e: Exception) {
            ExecutionResult(
                spoken = "Поиск не открылся",
                status = "Ошибка поиска",
                handled = false
            )
        }
    }
}