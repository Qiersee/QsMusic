package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchInputPolicyTest {

    @Test
    fun expandableTrailingActionDistinguishesClearAndCollapse() {
        assertEquals(
            ExpandableSearchTrailingAction.Collapse,
            resolveExpandableSearchTrailingAction(""),
        )
        assertEquals(
            ExpandableSearchTrailingAction.Clear,
            resolveExpandableSearchTrailingAction("a"),
        )
        assertEquals(
            ExpandableSearchTrailingAction.Clear,
            resolveExpandableSearchTrailingAction("   "),
        )
    }
}
