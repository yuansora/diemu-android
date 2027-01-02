package com.hongguo.android

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.android.auth.DiemuAuth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupLoginFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun home() = compose.onNode(hasTestTag("nav_home") or hasTestTag("nav_rail_home"))

    @Test fun firstLaunchOffersSkipOnlyWhenSignInIsAvailable() = withStartupLoginPreference(null) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val showLogin = BuildConfig.DIEMU_BRAND && DiemuAuth.get(context).state.value.let {
            it.configured && it.session == null
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            if (showLogin) {
                home().assertDoesNotExist()
                compose.onNodeWithTag("onboarding_guide").assertDoesNotExist()
                compose.onNodeWithTag("diemu_auth_login_submit").assertExists()
                compose.onNodeWithTag("startup_login_skip").performClick()
            } else {
                compose.onNodeWithTag("startup_login_skip").assertDoesNotExist()
            }
            home().assertExists()
            scenario.recreate()
            compose.onNodeWithTag("startup_login_skip").assertDoesNotExist()
            home().assertExists()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag("startup_login_skip").assertDoesNotExist()
            home().assertExists()
        }
    }
}
