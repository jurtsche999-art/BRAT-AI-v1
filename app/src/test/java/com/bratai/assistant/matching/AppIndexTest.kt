package com.bratai.assistant.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Индекс приложений и алиасы: чистая логика, без Android.
class AppIndexTest {

    private val installed = listOf(
        AppIndex.App("YouTube", "com.google.android.youtube", "youtube"),
        AppIndex.App("Telegram", "org.telegram.messenger", "messenger"),
        AppIndex.App("Ozon", "ru.ozon.app.android", "ozon"),
        AppIndex.App("WhatsApp", "com.whatsapp", "whatsapp"),
        AppIndex.App("MAX", "ru.oneme.app", "app"),
        AppIndex.App("Максидом", "ru.maxidom.app", "maxidom"),
        AppIndex.App("ВКонтакте", "com.vkontakte.android", "vk")
    )

    private val aliases = mapOf(
        "ютуб" to "YouTube",
        "ютьюб" to "YouTube",
        "телега" to "Telegram",
        "телегам" to "Telegram",
        "азон" to "Ozon",
        "вотсап" to "WhatsApp",
        "вк" to "ВКонтакте"
    )

    private fun index(): AppIndex {

        val index = AppIndex(null)
        index.refreshNow(installed, aliases)
        return index
    }

    @Test
    fun findsLatinLabel() {

        assertEquals("com.google.android.youtube", index().find("youtube")?.packageName)
    }

    @Test
    fun findsCyrillicByAlias() {

        val index = index()

        assertEquals("com.google.android.youtube", index.find("ютуб")?.packageName)
        assertEquals("org.telegram.messenger", index.find("телега")?.packageName)
        assertEquals("ru.ozon.app.android", index.find("азон")?.packageName)
        assertEquals("com.whatsapp", index.find("вотсап")?.packageName)
    }

    @Test
    fun findsByPhoneticsWithoutAlias() {

        // Алиасов нет — работает только фонетика и Левенштейн.
        val index = AppIndex(null)
        index.refreshNow(installed, emptyMap())

        assertEquals("org.telegram.messenger", index.find("телегам")?.packageName)
        assertEquals("com.google.android.youtube", index.find("ютьюб")?.packageName)
    }

    @Test
    fun shortNameDoesNotGrabWrongApp() {

        val match = index().find("макс")

        assertTrue(
            "«макс» не должен открывать Максидом: ${match?.packageName}",
            match == null || match.packageName == "ru.oneme.app"
        )
    }

    @Test
    fun indexDeduplicatesPackages() {

        val doubled = installed + installed
        val index = AppIndex(null)
        index.refreshNow(doubled, emptyMap())

        val packages = index.apps().map { it.packageName }
        assertEquals("пакеты не должны дублироваться", packages.size, packages.distinct().size)
    }

    @Test
    fun aliasesAddOneNameEach() {

        val index = AppIndex(null)
        index.refreshNow(installed, mapOf("ютуб" to "YouTube", "ютьюб" to "YouTube"))

        val labels = index.apps().map { it.label.lowercase() }

        // Названия не повторяются: «YouTube» один раз, плюс два алиаса.
        assertEquals("дубли имён в индексе", labels.size, labels.distinct().size)
        assertEquals(installed.size + 2, index.apps().size)
    }

    @Test
    fun parsesAliasesFile() {

        val candidates = listOf(
            File("src/main/assets/app_aliases.json"),
            File("app/src/main/assets/app_aliases.json")
        )

        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("app_aliases.json не найден", file)

        val parsed = AppIndex.parseAliases(file!!.readText())

        listOf("ютуб", "телега", "азон", "вотсап", "вк", "макс").forEach { spoken ->
            assertTrue("нет алиаса $spoken", parsed.containsKey(spoken))
        }

        assertEquals("YouTube", parsed["ютуб"])
        assertEquals("Telegram", parsed["телега"])
    }

    @Test
    fun aliasResolutionIsPhoneticAware() {

        assertEquals("Telegram", AppIndex.resolveAlias("Телегам", aliases))
        assertEquals("Ozon", AppIndex.resolveAlias("азон", aliases))
        assertNull(AppIndex.resolveAlias("марсианский грузовик", aliases))
    }
}
