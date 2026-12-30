package com.bratai.assistant.speech.sherpa

import java.io.File
import java.util.zip.ZipInputStream

// Определение и разбор zip с моделью распознавания.
//
// Поддерживаются оба семейства:
//   zipformer — encoder.onnx + decoder.onnx + joiner.onnx + tokens.txt (+ bpe.model)
//   T-one/GigaAM — один *.onnx + tokens.txt
// Файлы берутся ТОЛЬКО из одного архива; формат определяется по содержимому,
// а не по имени архива. Чистая логика (без Android) — проверяется тестами.
object ModelZip {

    enum class Format { ZIPFORMER, SINGLE_ONNX, UNKNOWN }

    data class Plan(
        val format: Format,
        val folderName: String,
        val fileNames: List<String>,
        // Что не так — текст для человека, если null — всё в порядке.
        val error: String? = null
    ) {
        val ok: Boolean get() = error == null
    }

    // zipformer: ровно эти четыре обязательных имени (без учёта регистра).
    private val ZIPFORMER_FILES = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")

    // Разбор списка имён из архива (могут быть в подпапках).
    fun plan(options: String, namesInArchive: List<String>): Plan {

        val clean = namesInArchive
            .map { it.replace('\\', '/') }
            .filter { it.isNotBlank() && !it.endsWith("/") }

        val baseNames = clean.map { it.substringAfterLast('/') }

        val onnx = baseNames.filter { it.endsWith(".onnx", ignoreCase = true) }.distinct()
        // Любой файл, в имени которого есть «tokens» и расширение .txt.
        val tokens = baseNames.firstOrNull {
            it.lowercase().contains("tokens") && it.lowercase().endsWith(".txt")
        }

        // 1. Сначала zipformer: нужны все три onnx + tokens.
        val hasAllZipformer = ZIPFORMER_FILES.all { required ->
            baseNames.any { it.equals(required, ignoreCase = true) }
        }

        if (hasAllZipformer) {
            return Plan(Format.ZIPFORMER, "zipformer-ru", ZIPFORMER_FILES + listOfNotNull(
                baseNames.firstOrNull { it.equals("bpe.model", ignoreCase = true) }
            ))
        }

        // 2. Один onnx + tokens — T-one/GigaAM.
        when {
            onnx.isEmpty() -> return Plan(
                Format.UNKNOWN, options,
                emptyList(), "В архиве нет .onnx"
            )

            tokens == null -> return Plan(
                Format.UNKNOWN, options,
                emptyList(), "В архиве нет файла tokens*.txt рядом с моделью"
            )

            onnx.size > 1 -> return Plan(
                Format.UNKNOWN, options,
                emptyList(), "В архиве больше одной модели — не выбираю"
            )

            else -> {
                // Имя папки — из названия модели: t-one_model.onnx → t-one
                val base = onnx.first().removeSuffix(".onnx").substringAfterLast('/')
                val folder = when {
                    base.startsWith("gigaam", ignoreCase = true) -> "gigaam"
                    base.startsWith("t-one", ignoreCase = true) ||
                        base.startsWith("tone", ignoreCase = true) -> "t-one"
                    else -> base.removeSuffix("_model").ifBlank { "custom-model" }
                }

                return Plan(Format.SINGLE_ONNX, folder, listOf(onnx.first(), tokens))
            }
        }
    }

    // Распаковать нужные файлы во временную папку (плоско, по базовому имени).
    // Возвращает список реально извлечённых файлов.
    fun extract(stream: ZipInputStream, target: File, wanted: List<String>): List<File> {

        target.mkdirs()

        val written = ArrayList<File>()
        val wantedLower = wanted.map { it.lowercase() }

        while (true) {

            val entry = try {
                stream.nextEntry ?: break
            } catch (e: Exception) {
                throw IllegalStateException("Архив повреждён", e)
            }

            if (entry.isDirectory) continue

            val base = entry.name.replace('\\', '/').substringAfterLast('/')
            if (base.lowercase() !in wantedLower) continue

            val out = File(target, base)
            out.outputStream().use { output -> stream.copyTo(output, 256 * 1024) }
            written.add(out)
        }

        return written
    }

    // Имя файла модели для нативной загрузки: единственный .onnx в папке.
    fun singleOnnx(dir: File): File? =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".onnx", ignoreCase = true) }
            ?.singleOrNull()
}