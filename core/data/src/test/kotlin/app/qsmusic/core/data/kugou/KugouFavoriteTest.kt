package app.qsmusic.core.data.kugou

import app.qsmusic.core.data.player.KugouFiles
import org.junit.Assert.*
import org.junit.Test

class KugouFavoriteTest {
    @Test fun matchesQualityVariantsButNotDifferentRecordings() {
        val search = favoriteFileIds("SQ", KugouFiles("Base", "HQ", "sq", "HR"))
        val cloud = favoriteFileIds("BASE", null)
        assertTrue(search.any(cloud::contains))
        assertEquals(setOf("base", "hq", "sq", "hr"), search)
        assertFalse(search.any(favoriteFileIds("Other", null)::contains))
    }

    @Test fun missingVariantsAreNotSharedIds() {
        assertEquals(setOf("abc"), favoriteFileIds("ABC", KugouFiles(null, "0", " ", "abc")))
    }
}
