package app.qsmusic.core.designsystem.component

import androidx.compose.ui.semantics.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuStateSemanticsTest {

    @Test
    fun mixedMenuPreservesLeadingIconAndNeverMarksActionsAsUnselected() {
        val items = listOf(
            MorphMenuItem(
                label = "Vocal Separation",
                icon = 101,
                checked = true,
                role = MenuItemRole.Toggle,
            ),
            MorphMenuItem(
                label = "Add to Playlist",
                icon = 102,
                children = listOf(MorphMenuItem("Favorites")),
                role = MenuItemRole.Action,
            ),
            MorphMenuItem(
                label = "Download",
                icon = 103,
                enabled = false,
                disabledReason = "Unavailable offline",
                role = MenuItemRole.Action,
            ),
            MorphMenuItem(
                label = "Remove",
                icon = 104,
                destructive = true,
                role = MenuItemRole.Action,
            ),
        )
        val plan = resolveMenuLayout(items)
        assertTrue(plan.reserveLeadingIconColumn)
        assertTrue(plan.reserveTrailingCheckColumn)

        // Toggle row keeps BOTH its leading icon AND checked = true
        assertTrue(plan.rows[0].showLeadingIcon)
        assertEquals(true, plan.rows[0].checkedState)
        assertEquals(Role.Switch, plan.rows[0].semanticsRole)

        // Normal Action rows in the same menu MUST have checkedState == null (not false!)
        assertTrue(plan.rows[1].showLeadingIcon)
        assertNull("Action row with children must not be read as unselected", plan.rows[1].checkedState)
        assertTrue(plan.rows[1].showChevron)
        assertEquals(Role.Button, plan.rows[1].semanticsRole)

        assertNull("Disabled action row must not be read as unselected", plan.rows[2].checkedState)
        assertFalse(plan.rows[2].item.enabled)
        assertEquals("Unavailable offline", plan.rows[2].item.disabledReason)

        assertNull("Destructive action row must not be read as unselected", plan.rows[3].checkedState)
        assertTrue(plan.rows[3].item.destructive)
    }

    @Test
    fun radioGroupWithLeadingSourceIconsAndTrailingValueKeepsAllColumnsSeparate() {
        val items = listOf(
            MorphMenuItem(
                label = "Spotify",
                icon = 201,
                checked = true,
                role = MenuItemRole.Radio,
                value = "320 kbps",
                trailing = {},
            ),
            MorphMenuItem(
                label = "NetEase",
                icon = 202,
                checked = false,
                role = MenuItemRole.Radio,
                value = "FLAC",
                trailing = {},
            ),
            MorphMenuItem(
                label = "Manual Match",
                icon = 203,
                role = MenuItemRole.Action,
            ),
        )
        val plan = resolveMenuLayout(items)
        assertTrue(plan.reserveLeadingIconColumn)
        assertTrue(plan.reserveTrailingCheckColumn)

        // Selected and unselected radio rows both keep leading icon & radio role
        assertTrue(plan.rows[0].showLeadingIcon)
        assertEquals(true, plan.rows[0].checkedState)
        assertEquals(Role.RadioButton, plan.rows[0].semanticsRole)
        assertEquals("320 kbps", plan.rows[0].item.value)

        assertTrue(plan.rows[1].showLeadingIcon)
        assertEquals(false, plan.rows[1].checkedState)
        assertEquals(Role.RadioButton, plan.rows[1].semanticsRole)

        // Trailing action in radio menu stays Action (checkedState == null)
        assertTrue(plan.rows[2].showLeadingIcon)
        assertNull(plan.rows[2].checkedState)
        assertEquals(Role.Button, plan.rows[2].semanticsRole)
    }
}
