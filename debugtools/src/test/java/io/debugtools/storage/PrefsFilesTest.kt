package io.debugtools.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PrefsFilesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val files = PrefsFiles(context) { listOf("zeta", "app") }

    @Test
    fun `files are listed by name`() {
        assertEquals(listOf("app", "zeta"), files.names())
    }

    @Test
    fun `entries keep their types and come sorted by key`() {
        prefs.edit().putString("token", "t").putBoolean("is_logged_in", true).putInt("count", 3)
            .putStringSet("tags", setOf("a", "b")).commit()

        val entries = files.entries("app")

        assertEquals(listOf("count", "is_logged_in", "tags", "token"), entries.map { it.key })
        assertEquals(
            listOf(PrefType.INT, PrefType.BOOLEAN, PrefType.STRING_SET, PrefType.STRING),
            entries.map { it.type },
        )
    }

    @Test
    fun `a change is seen by the app's own preferences object at once`() {
        files.put("app", "is_logged_in", false)
        files.put("app", "count", 7L)

        assertEquals(false, prefs.getBoolean("is_logged_in", true))
        assertEquals(7L, prefs.getLong("count", 0))
    }

    @Test
    fun `a key can be removed and a file cleared`() {
        prefs.edit().putString("a", "1").putString("b", "2").commit()

        files.remove("app", "a")
        assertNull(prefs.getString("a", null))

        files.clear("app")
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun `typed text is read as the key's type, or refused`() {
        assertEquals(true, PrefType.BOOLEAN.parse(" TRUE "))
        assertNull(PrefType.BOOLEAN.parse("yes"))
        assertEquals(12, PrefType.INT.parse("12"))
        assertNull(PrefType.INT.parse("twelve"))
        assertEquals(setOf("a", "b"), PrefType.STRING_SET.parse("a\n b \n\n"))
        assertEquals(" keep spaces ", PrefType.STRING.parse(" keep spaces "))
    }
}
