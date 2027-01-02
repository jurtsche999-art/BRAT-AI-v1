package com.bratai.assistant.kb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Задание 02.01.27: готовка — не выдумка модели, а поиск; стем с хвостовым
// пробелом («борщ » в базе) не должен превращать рецепт в тишину.
class RecipeGateTest {

    @Test
    fun cookingGoesToSearchNotModel() {

        assertTrue("рецепт борща — в поиск", SearchGate.isFactual("как сварить борщ"))
        assertTrue(SearchGate.isFactual("как приготовить плов"))
        assertTrue(SearchGate.isFactual("рецепт блинов"))
        assertTrue("ингредиенты — тоже поиск", SearchGate.isFactual("какие ингредиенты для борща"))
    }

    @Test
    fun chatStaysWithModel() {

        assertFalse("болтовня — модели", SearchGate.isFactual("как дела"))
        assertFalse(SearchGate.isFactual("расскажи анекдот"))
        assertFalse("перевод — модели", SearchGate.isFactual("переведи привет"))
    }

    @Test
    fun plainFactsStillSearch() {

        assertTrue(SearchGate.isFactual("какая столица Австралии"))
        assertTrue(SearchGate.isFactual("где находится Пенза"))
    }
}