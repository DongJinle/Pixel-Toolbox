@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package net.codex.nativeclone

import android.app.UiModeManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import local.pixel.simconfig.*

/**
 * One page, one activity: opening and going back are left to the system, predictive back included.
 * Do not add page transitions of our own, or the pages stop matching each other.
 */
abstract class PageActivity : ComponentActivity() {
    internal val model by lazy { Model.get(this) }
    internal val asks = Asks()
    private var front by mutableStateOf(false)
    private val phonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.phoneAnswered(it) }
    protected fun requestPhone() = phonePermission.launch(android.Manifest.permission.READ_PHONE_STATE)
    protected fun open(page: Class<*>) = startActivity(Intent(this, page))

    protected fun show(content: @Composable () -> Unit) {
        enableEdgeToEdge()
        setContent {
            val dark = model.theme == 2 || (model.theme == 0 && isSystemInDarkTheme())
            val colors = if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialExpressiveTheme(colorScheme = colors, typography = AppType, motionScheme = MotionScheme.expressive()) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                    LaunchedEffect(model.tools.root) { if (!model.tools.root) model.readBare() else model.scan(force = !model.loaded) }
                    Box(Modifier.fillMaxSize().background(colors.surfaceContainer)) { content() }
                    Dialogs(model, front, ::requestPhone, asks)
                }
            }
        }
    }
    override fun onStart() { super.onStart(); model.start() }
    override fun onStop() { super.onStop(); model.stop() }
    override fun onResume() { super.onResume(); front = true; model.resume() }
    override fun onPause() { super.onPause(); front = false }
}

class StatusActivity : PageActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); show { StatusPage(model.tools, ::finish) } }
}
class SimActivity : PageActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show { SimPage(model, asks, ::finish) { open(SimDetailActivity::class.java) } }
    }
}
class SimDetailActivity : PageActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (model.detail == null) return finish() // The process was restarted; the list behind is read anew.
        show { DetailPage(model, asks, ::finish, ::requestPhone) }
    }
}

class MainActivity : PageActivity() {
    /** Applies the chosen theme to every page of the app, launch screen included. */
    private fun nightMode() = getSystemService(UiModeManager::class.java).setApplicationNightMode(
        listOf(UiModeManager.MODE_NIGHT_AUTO, UiModeManager.MODE_NIGHT_NO, UiModeManager.MODE_NIGHT_YES)[model.theme])

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (forwardShortcut(intent)) return
        nightMode()
        show {
            Hub(model.tools, model.bare, { model.withPhone(::requestPhone) {
                if (it) model.readBare() else android.widget.Toast.makeText(this, "没有电话权限，可以在系统设置里允许", android.widget.Toast.LENGTH_LONG).show()
            } }, model.current, model.status, model.loaded, model.pendingReload.isNotEmpty(), model.theme, { model.switchTheme(); nightMode() },
                openSim = { open(SimActivity::class.java) }, openStatus = { open(StatusActivity::class.java) })
        }
    }

    override fun onResume() { super.onResume(); model.tools.checkUpdate() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forwardShortcut(intent)
    }

    /** v1.0 clone shortcuts targeted this activity directly; hand them to the silent trampoline. */
    @Suppress("DEPRECATION")
    private fun forwardShortcut(i: Intent?): Boolean {
        val pkg = i?.getStringExtra(CloneBackend.EXTRA_OPEN_CLONE)
        if (!CloneBackend.validPackage(pkg)) return false
        startActivity(CloneBackend.buildLaunchIntent(this, pkg, i!!.getIntExtra(CloneBackend.EXTRA_CLONE_USER_ID, -1)))
        finish()
        overridePendingTransition(0, 0)
        return true
    }
}
