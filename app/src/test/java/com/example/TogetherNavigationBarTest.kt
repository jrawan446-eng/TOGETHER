package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.components.TogetherBottomBar
import com.example.ui.components.TogetherTab
import com.example.ui.theme.TogetherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TogetherNavigationBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `bottom bar displays 5 ordered items and handles selection`() {
        var selected = TogetherTab.AI_CHAT
        composeRule.setContent {
            TogetherTheme(darkTheme = true) {
                TogetherBottomBar(
                    currentTab = selected,
                    onSelectTab = { selected = it }
                )
            }
        }

        assertEquals(
            listOf(
                TogetherTab.AI_CHAT,
                TogetherTab.CALLS,
                TogetherTab.TOGETHER,
                TogetherTab.STATUS,
                TogetherTab.CONTACTS
            ),
            TogetherTab.entries
        )

        composeRule.onNodeWithTag("nav_ai_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_calls").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_together").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_status").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_contacts").assertIsDisplayed()

        composeRule.onNodeWithText("AI Chat").assertIsDisplayed()
        composeRule.onNodeWithText("Calls").assertIsDisplayed()
        composeRule.onNodeWithText("Together").assertIsDisplayed()
        composeRule.onNodeWithText("Status").assertIsDisplayed()
        composeRule.onNodeWithText("Contacts").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_together").performClick()
        assertEquals(TogetherTab.TOGETHER, selected)

        composeRule.onNodeWithTag("nav_status").performClick()
        assertEquals(TogetherTab.STATUS, selected)
    }
}
