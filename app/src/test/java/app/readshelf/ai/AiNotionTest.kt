package app.readshelf.ai

import app.readshelf.data.ai.AiService
import app.readshelf.data.ai.NotionService
import app.readshelf.data.db.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiNotionTest {
    @Test fun parsesFencedJson() {
        val r = AiService.parse("Here you go:\n```json\n{\"summary\":\"A desert planet.\",\"learnings\":[\"Fear is the mind-killer\",\" \"],\"themes\":[\"Power\"]}\n```")
        assertEquals("A desert planet.", r.summary)
        assertEquals(listOf("Fear is the mind-killer"), r.learnings)
        assertEquals(listOf("Power"), r.themes)
    }

    @Test fun promptHasDetails() {
        val p = AiService.prompt(LibraryItem(id = "x", title = "Dune", authors = "Frank Herbert", pageCount = 412))
        assertTrue(p.contains("Title: Dune") && p.contains("Author: Frank Herbert") && p.contains("Pages: 412"))
    }

    @Test fun notionIdsFromLinks() {
        assertEquals("1f2e3d4c-5b6a-4798-8a9b-0c1d2e3f4a5b",
            NotionService.pageId("https://www.notion.so/myspace/ReadShelf-1f2e3d4c5b6a47988a9b0c1d2e3f4a5b?pvs=4"))
        assertEquals("1f2e3d4c-5b6a-4798-8a9b-0c1d2e3f4a5b", NotionService.pageId("1f2e3d4c-5b6a-4798-8a9b-0c1d2e3f4a5b"))
        assertEquals(null, NotionService.pageId("https://notion.so/nothing-here"))
    }

    @Test fun notionBodyHasSummaryAndLearnings() {
        val b = NotionService.body(LibraryItem(id = "x", title = "Dune", aiSummary = "Sand.", aiLearnings = "One\n- Two"), emptyList())
        val s = b.toString()
        assertTrue(s.contains("AI summary") && s.contains("Key learnings") && s.contains("Two"))
        val props = NotionService.properties(LibraryItem(id = "x", title = "Dune, Part 1", genres = "Sci-Fi, Classic"), 50.0).toString()
        assertTrue(props.contains("\"Sci-Fi\"") && props.contains("0.5"))
    }
}
