package com.radarway.app.nav

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ingestion category table (`tools/search-index/categories.json`, read by
 * `build_poi_index.py`) and the on-device synonym table ([FrenchSynonyms.ALL]) must describe the
 * same categories and the same OSM tags: otherwise the app would ask the index for a category
 * that was never built, or show a category the index cannot answer.
 */
class SearchCategoriesParityTest {

    private fun categoriesFile(): File {
        val candidates = listOf(
            File("../tools/search-index/categories.json"),
            File("tools/search-index/categories.json"),
            File("../../tools/search-index/categories.json")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("tools/search-index/categories.json not found from ${File(".").absolutePath}")
    }

    private data class Tag(val key: String, val values: List<String>)

    private data class Category(val id: String, val label: String, val tags: List<Tag>)

    private fun fromJson(text: String): List<Category> {
        val root = JSONArray(text.trim())
        return (0 until root.length()).map { i ->
            val obj: JSONObject = root.getJSONObject(i)
            val tags = obj.getJSONArray("osm_tags")
            Category(
                id = obj.getString("id"),
                label = obj.getString("label_fr"),
                tags = (0 until tags.length()).map { j ->
                    val tag = tags.getJSONObject(j)
                    val values = tag.optJSONArray("values")?.let { arr ->
                        (0 until arr.length()).map { arr.getString(it) }.sorted()
                    }.orEmpty()
                    Tag(tag.getString("key"), values)
                }.sortedWith(compareBy({ it.key }, { it.values.joinToString(",") }))
            )
        }.sortedBy { it.id }
    }

    private fun fromCode(): List<Category> = FrenchSynonyms.ALL.map { cat ->
        Category(
            id = cat.id,
            label = cat.labelFr,
            tags = cat.osmTags.map { tag -> Tag(tag.key, tag.values.sorted()) }
                .sortedWith(compareBy({ it.key }, { it.values.joinToString(",") }))
        )
    }.sortedBy { it.id }

    @Test
    fun categoriesJsonAndFrenchSynonymsDescribeTheSameCategoriesAndTags() {
        val json = fromJson(categoriesFile().readText())
        val code = fromCode()

        assertTrue("categories.json is empty", json.isNotEmpty())
        assertEquals("category ids differ", code.map { it.id }, json.map { it.id })
        assertEquals("labels differ", code.map { it.label }, json.map { it.label })
        assertEquals("osm tags differ", code.map { it.tags }, json.map { it.tags })
    }
}
