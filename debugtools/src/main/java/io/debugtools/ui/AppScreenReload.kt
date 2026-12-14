package io.debugtools.ui

import androidx.activity.ComponentActivity

/**
 * Makes a change that answers requests differently (a mock, the environment) show at once: when the tester
 * leaves the tools, the app's screen is built again with new ViewModels, which ask the server (or the mock)
 * again. The navigation back stack and the session stay; only the screens' loaded data goes.
 */
internal object AppScreenReload {

    @Volatile
    private var pending = false

    val isPending: Boolean get() = pending

    fun request() {
        pending = true
    }

    /** Called when one of the app's activities comes back to the front. */
    fun applyTo(activity: ComponentActivity) {
        if (!pending || activity is DebugToolsActivity) return
        pending = false
        // recreate() alone keeps the ViewModels, and with them the old answers: drop them first.
        activity.viewModelStore.clear()
        activity.recreate()
    }
}
