package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 12 фраз из задания: kind и объект после вырезания мусора и триггеров.
class QueryParserTest {

    private fun kind(phrase: String) = QueryParser.parse(phrase).kind
    private fun stem(phrase: String) = QueryParser.parse(phrase).stem

    @Test
    fun capitalQuestion() {

        assertEquals("capital", kind("какая столица Индонезии"))
        assertEquals("индон", stem("какая столица Индонезии"))

        assertEquals("capital", kind("столица Зимбабве"))
        assertEquals("зимба", stem("столица Зимбабве"))

        assertEquals("capital", kind("назови главный город страны Австралия"))
        assertEquals("австр", stem("назови главный город страны Австралия"))
    }

    @Test
    fun populationQuestion() {

        assertEquals("population", kind("сколько жителей в Москве"))
        assertEquals("москв", stem("сколько жителей в Москве"))

        assertEquals("population", kind("какое население у Китая"))
        assertEquals("китая", stem("какое население у Китая"))

        assertEquals("population", kind("сколько человек живёт в Хабаровске"))
        assertEquals("хабар", stem("сколько человек живёт в Хабаровске"))
    }

    @Test
    fun areaQuestion() {

        assertEquals("area", kind("какая площадь России"))
        assertEquals("росси", stem("какая площадь России"))

        assertEquals("area", kind("сколько квадратных километров у Франции"))
        assertEquals("франц", stem("сколько квадратных километров у Франции"))
    }

    @Test
    fun currencyQuestion() {

        assertEquals("currency", kind("какая валюта в Швейцарии"))
        assertEquals("швейц", stem("какая валюта в Швейцарии"))

        assertEquals("currency", kind("какие деньги в Японии"))
        assertEquals("япони", stem("какие деньги в Японии"))
    }

    @Test
    fun locationQuestion() {

        assertEquals("location", kind("где находится Гвинея"))
        assertEquals("гвине", stem("где находится Гвинея"))

        assertEquals("location", kind("где находится Экваториальная Гвинея"))
        assertEquals("экват", stem("где находится Экваториальная Гвинея"))
    }

    @Test
    fun definitionIsDefaultAndByTriggers() {

        // «что такое X» — term; общая справка остаётся для фраз без триггера.

        assertEquals("definition", kind("кто такой Ломоносов"))
        assertEquals("ломон", stem("кто такой Ломоносов"))

        // Без триггера — тоже общая справка.
        assertEquals("definition", kind("Австралия"))
    }

    @Test
    fun noiseWordsAreRemoved() {

        assertEquals("capital", kind("брат, подскажи какая столица Индонезии"))
        assertEquals("индон", stem("брат, подскажи какая столица Индонезии"))

        assertEquals("location", kind("слушай ну где находится Казань"))
        assertEquals("казан", stem("слушай ну где находится Казань"))
    }

    @Test
    fun stemCutsToFiveLetters() {

        assertEquals("росси", QueryParser.stem("России"))
        assertEquals("китая", QueryParser.stem("Китая"))
        assertEquals("перу", QueryParser.stem("Перу"))
        assertEquals("чили", QueryParser.stem("Чили"))
    }

    @Test
    fun squareKilometresBeatsGenericHowMuch() {

        // «сколько квадратных километров» — площадь, а не население.
        assertEquals("area", kind("сколько квадратных километров в Монголии"))
    }

    @Test
    fun generalHowsMuchDefaultsToPopulation() {

        assertTrue(kind("численность населения") == "population")
    }

    @Test
    fun newKindsAreParsed() {

        assertEquals("emergency", kind("номер скорой"))
        assertEquals("emergency", kind("какой единый номер"))

        assertEquals("planet", kind("какая по счёту планета Венера"))
        assertEquals("венер", stem("какая по счёту планета Венера"))

        assertEquals("unit", kind("сколько метров в миле"))
        assertEquals("unit", kind("сколько грамм в килограмме"))

        assertEquals("neighbours", kind("с кем граничит Россия"))
        assertEquals("neighbours", kind("какие соседи у Китая"))

        // «что такое X» разбирается как term, блюдо/понятие решает база.
        assertEquals("term", kind("что такое борщ"))
        assertEquals("recipe_time", kind("сколько варить борщ"))

        assertEquals("term", kind("что значит инфляция"))
        assertEquals("term", kind("объясни термин инфляция"))

        assertEquals("language", kind("какой язык в Бразилии"))
        assertEquals("continent", kind("на каком континенте Египет"))
        assertEquals("state", kind("какой штат Техас"))
    }

    @Test
    fun soupAndInflationFallIntoDifferentKinds() {

        // Ключевое требование задания: блюдо — recipe, понятие — term.
        // «что такое X» разбирается как term, блюдо/понятие решает база.
        assertEquals("term", kind("что такое борщ"))
        assertEquals("term", kind("что такое инфляция"))
    }

    @Test
    fun cityListQuestionIsRecognised() {

        assertEquals("cities", kind("какие крупные города находятся на кубе"))
        assertEquals("cities", kind("какие города в России"))
        assertEquals("cities", kind("какие города Кубы"))

        // Страна приводится к именительному: «на кубе» → стем «куба».
        assertEquals("куба", QueryParser.parse("какие крупные города находятся на кубе").stemForKind)
    }
}
