package com.bratai.assistant.speech.sherpa

import java.io.File

// Состояние модели для экрана настроек — одним объектом, чтобы всё было видно:
// что выбрано, какие модели лежат на диске, что из скачанного не прошло проверку.
object ModelStatus {

    enum class Ready { READY, MISSING, BROKEN }

    data class Item(
        val dir: String,
        val title: String,
        val kind: String,
        val ready: Ready,
        val sizeMb: Long,
        val active: Boolean
    )

    // Строка статуса: одно предложение, по которому понятно, что делать.
    fun line(item: Item, reason: String = ""): String = when (item.ready) {
        Ready.READY ->
            "${item.title}: готова, ${item.sizeMb} МБ" + if (item.active) " · включена" else ""
        Ready.MISSING ->
            "${item.title}: не скачана" + if (item.sizeMb > 0) " (${item.sizeMb} МБ на диске)" else ""
        Ready.BROKEN ->
            "${item.title}: файлы не прошли проверку" +
                if (reason.isNotEmpty()) " — $reason" else " — скачай заново"
    }

    // Список: zipformer, t-one, gigaam и своё из zip.
    fun items(manager: SherpaModelManager): List<Item> {

        val active = manager.activeDirName()
        val result = ArrayList<Item>()

        result.add(
            Item(
                dir = SherpaModelManager.DIR_NAME,
                title = "zipformer-small-ru",
                kind = "streaming",
                ready = if (manager.isBuiltInReady()) Ready.READY else Ready.MISSING,
                sizeMb = manager.sizeOf(SherpaModelManager.DIR_NAME),
                active = active == SherpaModelManager.DIR_NAME
            )
        )

        for (entry in manager.extraModels()) {

            val ready = when {
                manager.isExtraReady(entry.key) -> Ready.READY
                manager.sizeOf(entry.dir) > 0 -> Ready.BROKEN
                else -> Ready.MISSING
            }

            result.add(
                Item(
                    dir = entry.dir,
                    title = entry.key,
                    kind = if (entry.key == "tone") "streaming" else "offline",
                    ready = ready,
                    sizeMb = manager.sizeOf(entry.dir),
                    active = active == entry.dir
                )
            )
        }

        for (dir in manager.customDirs()) {
            result.add(
                Item(
                    dir = dir,
                    title = dir,
                    kind = "своя",
                    ready = if (manager.isModelDir(File(manager.baseDir(), dir))) Ready.READY else Ready.BROKEN,
                    sizeMb = manager.sizeOf(dir),
                    active = active == dir
                )
            )
        }

        return result
    }

    // Кнопка для строки: что нажимать.
    fun action(item: Item): String = when {
        item.ready == Ready.MISSING -> "Скачать"
        item.ready == Ready.BROKEN -> "Скачать заново"
        item.active -> "Включена"
        else -> "Включить"
    }
}