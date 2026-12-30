package com.sdmusic.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.update.AppNotificationCategory
import com.sdmusic.app.data.update.AppNotificationItem
import com.sdmusic.app.data.update.AppNotificationStore
import com.sdmusic.app.data.update.AppNotificationUiState
import com.sdmusic.app.data.update.AppReleaseSummary
import com.sdmusic.app.ui.components.ProfilePopupMenu
import com.sdmusic.app.ui.components.SignOutConfirmationDialog
import com.sdmusic.app.ui.screens.NotificationScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileMenuAndNotificationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun notificationStore_prunesItemsOlderThanSevenDaysAutomatically() {
        var nowMs = 1_750_000_000_000L
        val store = AppNotificationStore(appContext = null, clock = { nowMs })

        store.upsert(
            AppNotificationItem(
                id = "recent_release",
                category = AppNotificationCategory.APP_RELEASE,
                title = "SD MUSIC v2.1.0",
                message = "New release notes",
                timestampMs = nowMs - TimeUnit.DAYS.toMillis(2)
            )
        )
        store.upsert(
            AppNotificationItem(
                id = "boundary_old",
                category = AppNotificationCategory.IMPORTANT_ALERT,
                title = "Old alert",
                message = "Should be removed",
                timestampMs = nowMs - TimeUnit.DAYS.toMillis(7)
            )
        )
        store.mergeReleases(
            listOf(
                AppReleaseSummary(
                    versionName = "2.2.0",
                    title = "New update: v2.2.0",
                    releaseNotes = "New feature: improved lyrics.",
                    publishedAtMs = nowMs - TimeUnit.DAYS.toMillis(1)
                ),
                AppReleaseSummary(
                    versionName = "1.9.0",
                    title = "Expired release v1.9.0",
                    releaseNotes = "Old release",
                    publishedAtMs = nowMs - TimeUnit.DAYS.toMillis(9)
                )
            )
        )

        assertEquals(2, store.state.value.items.size)
        assertTrue(store.state.value.items.any { it.id == "release_2.2.0" })
        assertTrue(store.state.value.items.any { it.id == "recent_release" })
        assertEquals(AppNotificationCategory.FEATURE_UPDATE, store.state.value.items.first { it.id == "release_2.2.0" }.category)

        // Advance clock by 5 days: recent_release (now 7 days old) expires, release_2.2.0 (now 6 days old) remains.
        nowMs += TimeUnit.DAYS.toMillis(5)
        store.pruneExpired(nowMs)

        assertEquals(1, store.state.value.items.size)
        assertEquals("release_2.2.0", store.state.value.items.first().id)

        // Advance 1 more day: release_2.2.0 (now 7 days old) expires automatically.
        nowMs += TimeUnit.DAYS.toMillis(1)
        store.pruneExpired(nowMs)
        assertTrue(store.state.value.items.isEmpty())
    }

    @Test
    fun timeBasedGreeting_returnsExpectedLabelByHour() {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 8)
        assertEquals("Good Morning", AppNotificationStore.timeBasedGreeting(cal))
        cal.set(Calendar.HOUR_OF_DAY, 14)
        assertEquals("Good Afternoon", AppNotificationStore.timeBasedGreeting(cal))
        cal.set(Calendar.HOUR_OF_DAY, 19)
        assertEquals("Good Evening", AppNotificationStore.timeBasedGreeting(cal))
        cal.set(Calendar.HOUR_OF_DAY, 23)
        assertEquals("", AppNotificationStore.timeBasedGreeting(cal))
    }

    @Test
    fun profilePopupMenu_rendersOptionsAndDispatchesActions() {
        var openedNotifications = 0
        var openedHelp = 0
        var signedOut = 0

        composeRule.setContent {
            SdMusicTheme {
                ProfilePopupMenu(
                    expanded = true,
                    authUser = AuthUser(
                        id = "u1",
                        email = "sudip@example.com",
                        fullName = "Sudip Debnath"
                    ),
                    unreadNotificationCount = 2,
                    isDark = true,
                    onDismiss = {},
                    onOpenProfile = {},
                    onOpenNotifications = { openedNotifications++ },
                    onOpenHelpFeedback = { openedHelp++ },
                    onSignOut = { signedOut++ }
                )
            }
        }

        composeRule.onNodeWithTag("profile_popup_menu").assertIsDisplayed()
        composeRule.onNodeWithText("Sudip Debnath").assertIsDisplayed()
        composeRule.onNodeWithText("sudip@example.com").assertIsDisplayed()
        composeRule.onNodeWithText("Good Morning").assertDoesNotExist()
        composeRule.onNodeWithText("Good Afternoon").assertDoesNotExist()
        composeRule.onNodeWithText("Good Evening").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_popup_notification").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("profile_popup_help_feedback").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("profile_popup_sign_out").assertIsDisplayed().performClick()

        assertEquals(1, openedNotifications)
        assertEquals(1, openedHelp)
        assertEquals(1, signedOut)
    }

    @Test
    fun profilePopupMenu_whenSignedOut_showsSignInTrigger() {
        var signInClicks = 0

        composeRule.setContent {
            SdMusicTheme {
                ProfilePopupMenu(
                    expanded = true,
                    authUser = null,
                    unreadNotificationCount = 0,
                    isDark = true,
                    onDismiss = {},
                    onOpenProfile = { signInClicks++ },
                    onOpenNotifications = {},
                    onOpenHelpFeedback = {},
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("profile_popup_menu").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_popup_sign_in").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("profile_popup_sign_out").assertDoesNotExist()
        assertEquals(1, signInClicks)
    }

    @Test
    fun signOutConfirmationDialog_cancelDoesNotSignOutAndConfirmSignsOut() {
        var confirmed = 0
        var dismissed = 0

        composeRule.setContent {
            SdMusicTheme {
                SignOutConfirmationDialog(
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ }
                )
            }
        }

        composeRule.onNodeWithTag("profile_sign_out_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_sign_out_cancel_button").performClick()
        assertEquals(0, confirmed)
        assertEquals(1, dismissed)

        composeRule.onNodeWithTag("profile_sign_out_confirm_button").performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun notificationScreen_showsItemsAndRetentionFooter() {
        val nowMs = System.currentTimeMillis()
        var markedItemId: String? = null
        val item = AppNotificationItem(
            id = "release_3.0.0",
            category = AppNotificationCategory.APP_RELEASE,
            title = "New update: SD MUSIC v3.0.0",
            message = "Major performance improvements and updated playback controls.",
            timestampMs = nowMs - TimeUnit.DAYS.toMillis(1),
            versionName = "3.0.0"
        )

        composeRule.setContent {
            SdMusicTheme {
                NotificationScreen(
                    notificationState = AppNotificationUiState(items = listOf(item)),
                    hasMiniPlayer = false,
                    onBack = {},
                    onRefresh = {},
                    onMarkAllRead = {},
                    onItemClick = { markedItemId = it.id },
                    onOpenItemAction = {}
                )
            }
        }

        composeRule.onNodeWithTag("notification_screen").assertIsDisplayed()
        composeRule.onNodeWithText("New update: SD MUSIC v3.0.0").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_item_release_3.0.0").performClick()
        assertEquals("release_3.0.0", markedItemId)
        composeRule.onNode(
            androidx.compose.ui.test.hasText("Major performance improvements and updated playback controls.") and
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())
        ).assertIsDisplayed()
        composeRule.onNodeWithText("If you enjoy SD MUSIC, please give a star on my GitHub repo.").assertIsDisplayed()
        composeRule.onNodeWithText("Open release").assertIsDisplayed()
    }
}
