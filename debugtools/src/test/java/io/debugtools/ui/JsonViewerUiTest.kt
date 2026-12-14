package io.debugtools.ui

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import io.debugtools.R
import io.debugtools.requests.JsonValue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class JsonViewerUiTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = object : ExternalResource() {
        override fun before() {
            val application = RuntimeEnvironment.getApplication()
            shadowOf(application.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = application.packageName
                    theme = android.R.style.Theme_Material_Light_NoActionBar
                },
            )
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private fun string(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Context>().getString(id, *args)

    /** `{"meta":{"page":1},"products":[{"id":0,"price":0}, … 40 of them]}` */
    private val response = JsonValue.Obj(
        listOf(
            "meta" to JsonValue.Obj(listOf("page" to JsonValue.Num("1"))),
            "products" to JsonValue.Arr(
                List(40) { JsonValue.Obj(listOf("id" to JsonValue.Num("$it"), "price" to JsonValue.Num("$it"))) },
            ),
        ),
    )

    @Test
    fun `a large part starts folded with its size, and opens and folds again with a tap`() {
        composeRule.setContent { JsonViewer(response) }

        composeRule.onNodeWithText("\"page\": 1").assertIsDisplayed()
        composeRule.onNodeWithText("\"products\": [ … ]  40 items").assertIsDisplayed()
        composeRule.onNodeWithText("\"id\": 39,").assertDoesNotExist()

        composeRule.onNodeWithText("\"products\": [ … ]  40 items").performClick()
        composeRule.onNodeWithText("\"products\": [").assertIsDisplayed()
        composeRule.onNodeWithText("\"id\": 39,").assertExists()

        composeRule.onNodeWithText("\"products\": [").performClick()
        composeRule.onNodeWithText("\"id\": 39,").assertDoesNotExist()
    }

    @Test
    fun `fold all leaves the root's fields on one line each, open all shows every value`() {
        composeRule.setContent { JsonViewer(response) }

        composeRule.onNodeWithText(string(R.string.debug_tools_json_fold_all)).performClick()
        composeRule.onNodeWithText("\"meta\": { … },  1 key").assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.debug_tools_json_open_all)).performClick()
        composeRule.onNodeWithText("\"page\": 1").assertIsDisplayed()
        composeRule.onNodeWithText("\"id\": 39,").assertExists()
    }

    @Test
    fun `a URL reads as written, with its slashes, and quotes and line breaks stay escaped`() {
        val doc = JsonValue.Obj(listOf("image" to JsonValue.Str("https://cdn.example.net/a.png"), "note" to JsonValue.Str("say \"hi\"\n")))

        composeRule.setContent { JsonViewer(doc) }

        composeRule.onNodeWithText("\"image\": \"https://cdn.example.net/a.png\",").assertIsDisplayed()
        composeRule.onNodeWithText("\"note\": \"say \\\"hi\\\"\\n\"").assertIsDisplayed()
    }
}
