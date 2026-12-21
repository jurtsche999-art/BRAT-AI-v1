package com.bratai.assistant.matching

import android.content.Context
import android.content.Intent
import android.content.IntentFilter

// Индекс установленных приложений: label + package + латинское имя.
// Android-часть (PackageManager, BroadcastReceiver) тонкая, вся логика — чистая.
class AppIndex(private val context: Context?) {

    companion object {

        const val ASSET_ALIASES = "app_aliases.json"

        // Regex'ы — в полях: normalizeAlias зовётся на каждое имя индекса при поиске.
        private val aliasPair = Regex("\"([^\"]*)\"\\s*:\\s*\"([^\"]*)\"")
        private val aliasNoise = Regex("[^а-яa-z0-9 ]")
        private val aliasSpaces = Regex("\\s+")

        // Разбор app_aliases.json (плоский объект «как говорят» → «как называется»).
        fun parseAliases(json: String): Map<String, String> {

            val map = LinkedHashMap<String, String>()

            val body = json.trim().removePrefix("{").removeSuffix("}")

            aliasPair.findAll(body).forEach { match ->
                val spoken = match.groupValues[1].trim()
                val label = match.groupValues[2].trim()
                if (spoken.isNotEmpty() && label.isNotEmpty()) {
                    map[spoken] = label
                }
            }

            return map
        }

        // Алиас → название: «телега» → «Telegram». Сначала точное, потом фонетическое.
        fun resolveAlias(spoken: String, aliases: Map<String, String>): String? {

            val key = normalizeAlias(spoken)

            aliases[key]?.let { return it }

            val phonetic = PhoneticMatcher.toPhoneticKey(key)

            aliases.entries.firstOrNull { (candidate, _) ->
                PhoneticMatcher.toPhoneticKey(candidate) == phonetic
            }?.let { return it.value }

            return null
        }

        fun normalizeAlias(text: String): String =
            text.lowercase()
                .replace('ё', 'е')
                .replace(aliasNoise, " ")
                .replace(aliasSpaces, " ")
                .trim()
                .removePrefix("приложение ")
                .removePrefix("программу ")
                .trim()
    }

    data class App(
        val label: String,
        val packageName: String,
        val latinLabel: String?
    )

    @Volatile private var indexed: List<App> = emptyList()

    @Volatile private var aliases: Map<String, String> = emptyMap()

    @Volatile private var ready = false

    private var receiver: android.content.BroadcastReceiver? = null

    val size: Int get() = indexed.size

    val isReady: Boolean get() = ready

    fun apps(): List<App> = indexed

    // Сборка индекса из «сырых» данных — без Android, покрывается тестом.
    fun build(
        raw: List<App>,
        aliasesMap: Map<String, String>
    ): List<App> {

        val seen = HashSet<String>()
        val result = ArrayList<App>()

        raw.forEach { app ->
            if (app.packageName.isBlank() || app.label.isBlank()) return@forEach
            if (!seen.add(app.packageName)) return@forEach
            result.add(app)
        }

        // Алиасы добавляем как отдельные «виртуальные» имена: «ютуб» → пакет YouTube
        // находится ещё до Левенштейна и точнее ему.
        val byLabel = result.associateBy { it.label.lowercase() }

        val aliasApps = ArrayList<App>()

        aliasesMap.forEach { (spoken, label) ->

            val target = byLabel[label.lowercase()] ?: return@forEach

            // Добавляем только самое сказанное имя («ютуб»): под ним алиас и находится.
            // Целевой label уже есть в индексе — второй раз его класть нельзя (дубли пакетов).
            if (spoken.equals(target.label, ignoreCase = true)) return@forEach

            aliasApps.add(
                App(
                    label = spoken,
                    packageName = target.packageName,
                    latinLabel = target.latinLabel
                )
            )
        }

        return result + aliasApps
    }

    fun refreshNow(raw: List<App>, aliasesMap: Map<String, String>) {

        aliases = aliasesMap
        indexed = build(raw, aliasesMap)
        ready = true
    }

    // Фоновое обновление: пока индекса нет, вызывающий работает по старым правилам.
    // Серия событий (установка/удаление пачки пакетов) не плодит потоки с полным перебором:
    // пока один перебор идёт, повтор запроса складывается в очередь и выполняется один раз.
    @Volatile private var refreshing = false

    @Volatile private var refreshQueued = false

    fun refreshInBackground(loader: () -> List<App>) {

        if (refreshing) {
            refreshQueued = true
            return
        }

        refreshing = true

        Thread({

            try {
                do {
                    refreshQueued = false
                    val raw = loader()
                    refreshNow(raw, aliases)
                } while (refreshQueued)
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "индекс приложений: ${e.message}")
            } finally {
                refreshing = false
            }
        }, "brat-app-index").start()
    }

    fun loadAliases() {

        if (aliases.isNotEmpty()) return

        val context = this.context ?: return

        aliases = try {
            val json = context.assets.open(ASSET_ALIASES).bufferedReader().use { it.readText() }
            parseAliases(json)
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "app_aliases.json: ${e.message}")
            emptyMap()
        }
    }

    // Поиск: алиас → точное/префиксное → фонетика.
    fun find(spoken: String): App? {

        if (spoken.isBlank()) return null

        val key = normalizeAlias(spoken)

        // 1. Алиас — самый точный сигнал, бьёт любую фонетику.
        resolveAlias(spoken, aliases)?.let { label ->

            val target = PhoneticMatcher.toPhoneticKey(label)

            return indexed.firstOrNull { normalizeAlias(it.label) == normalizeAlias(label) }
                ?: indexed.firstOrNull { PhoneticMatcher.toPhoneticKey(it.label) == target }
        }

        // 2. Точное совпадение названия.
        indexed.firstOrNull { normalizeAlias(it.label) == key }?.let { return it }

        // 3. Фонетика — раньше общего префикса: «макс» и «MAX» дают один ключ,
        //    а префикс мог бы увести в «Максидом».
        PhoneticMatcher.matchApp(
            key,
            indexed.map { PhoneticMatcher.AppEntry(it.label, it.packageName, it.latinLabel) }
        )?.let { entry -> indexed.firstOrNull { it.packageName == entry.packageName } }
            ?.let { return it }

        // 4. Префикс — только целые слова-кандидаты: для слова из одной части
        // проверяем совпадение слова в названии, иначе «макс» цепляет «Максидом».
        val keyParts = key.split(" ").filter { it.isNotEmpty() }

        val prefixMatches = indexed.filter { app ->

            if (keyParts.size > 1) return@filter normalizeAlias(app.label).startsWith(key)

            normalizeAlias(app.label).split(" ").any { word ->
                word.isNotEmpty() && word.startsWith(key) && key.length >= 2
            }
        }

        val exactWord = prefixMatches.filter { app ->
            normalizeAlias(app.label).split(" ").any { it == key }
        }

        val shortest = exactWord.ifEmpty { prefixMatches }.minByOrNull { it.label.length }

        return if (shortest != null && key.length >= 3) shortest else null
    }

    // Список установленных приложений с иконкой в трее (Android).
    private fun loadInstalled(): List<App> {

        val context = this.context ?: return emptyList()

        val manager = context.packageManager
        val result = ArrayList<App>()

        manager.getInstalledApplications(0).forEach { info ->

            if (manager.getLaunchIntentForPackage(info.packageName) == null) return@forEach

            val label = info.loadLabel(manager).toString()

            result.add(
                App(
                    label = label,
                    packageName = info.packageName,
                    latinLabel = latinFromPackage(info.packageName)
                )
            )
        }

        return result
    }

    private fun latinFromPackage(packageName: String): String? {

        val parts = packageName.split('.').filter { it.isNotEmpty() }
        val candidate = parts.lastOrNull() ?: return null

        return if (candidate.length >= 3 && candidate.all { it in 'a'..'z' || it in '0'..'9' }) {
            candidate
        } else {
            null
        }
    }

    // Старт: алиасы сразу, индекс — в фоне. Установка/удаление — только по событию.
    fun start() {

        loadAliases()
        refreshInBackground { loadInstalled() }
        registerPackageReceiver()
    }

    private fun registerPackageReceiver() {

        val context = this.context ?: return
        if (receiver != null) return

        val broadcast = object : android.content.BroadcastReceiver() {

            override fun onReceive(context: Context?, intent: Intent?) {

                val action = intent?.action ?: return
                if (!action.contains("PACKAGE_ADDED") && !action.contains("PACKAGE_REMOVED")) return

                // Только реальное событие установки/удаления, не каждый onResume.
                refreshInBackground { loadInstalled() }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }

        try {
            context.registerReceiver(broadcast, filter)
            receiver = broadcast
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "broadcast пакетов: ${e.message}")
        }
    }

    fun stop() {

        val context = this.context
        val registered = receiver

        if (context != null && registered != null) {
            try {
                context.unregisterReceiver(registered)
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "снятие broadcast: ${e.message}")
            }
        }

        receiver = null
    }
}