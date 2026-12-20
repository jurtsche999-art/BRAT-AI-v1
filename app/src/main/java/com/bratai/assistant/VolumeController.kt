package com.bratai.assistant

import android.content.Context
import android.media.AudioManager

// Реальная громкость медиа-потока. Ответ обязан содержать факт (проценты),
// а не «сделал громче» без действия.
class VolumeController(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var previousLevel = -1

    data class Result(
        val handled: Boolean,
        val spoken: String,
        val status: String,
        val percent: Int
    )

    fun currentPercent(): Int {
        return percentOf(currentLevel())
    }

    fun currentLevel(): Int {
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    fun maxLevel(): Int {
        return audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    // Изменить на steps шагов. Не ниже 1, если просили «тише»:
    // ноль означает «выключи», а это отдельная команда.
    fun change(steps: Int, allowZero: Boolean = false): Result {

        val max = maxLevel()

        val from = currentLevel()

        val target = (from + steps).coerceIn(if (allowZero) 0 else 1, max)

        if (target == from) {
            return Result(
                handled = false,
                spoken = if (steps > 0)
                    "Уже максимум, ${percentOf(from)}%"
                else
                    "Уже минимум, ${percentOf(from)}%",
                status = "Громкость не изменилась",
                percent = percentOf(from)
            )
        }

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)

        val now = currentLevel()

        // Плеер и режим «не беспокоить» не всегда дают изменить уровень.
        if (now != target) {
            return Result(
                handled = false,
                spoken = "Звук меняется, но включён режим тишины или нет активного плеера",
                status = "Громкость заблокирована системой",
                percent = percentOf(now)
            )
        }

        return Result(
            handled = true,
            spoken = (if (steps > 0) "Громче. " else "Тише. ") + "Сейчас ${percentOf(target)}%.",
            status = "Громкость ${percentOf(target)}%",
            percent = percentOf(target)
        )
    }

    fun mute(): Result {

        val from = currentLevel()

        if (from == 0) {
            return Result(false, "Звук уже выключен", "Звук выключен", 0)
        }

        previousLevel = from

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)

        return Result(true, "Выключил звук.", "Звук выключен", 0)
    }

    fun unmute(): Result {

        if (previousLevel <= 0) {
            val half = maxLevel() / 2
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, half, 0)
            return Result(true, "Вернул звук на ${percentOf(half)}%.", "Звук ${percentOf(half)}%", percentOf(half))
        }

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, previousLevel, 0)

        return Result(true, "Вернул звук на ${percentOf(previousLevel)}%.", "Звук ${percentOf(previousLevel)}%", percentOf(previousLevel))
    }

    private fun percentOf(level: Int): Int {

        val max = maxLevel()

        if (max <= 0) return 0

        return (level * 100 / max)
    }
}
