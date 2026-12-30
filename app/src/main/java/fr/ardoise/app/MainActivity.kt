package fr.ardoise.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.ardoise.app.ui.AppViewModel
import fr.ardoise.app.ui.ArdoiseApp
import fr.ardoise.app.ui.theme.ArdoiseTheme
import fr.ardoise.app.ui.theme.LocalIsDark

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { fr.ardoise.app.data.Gift.schedule(this) }
        fr.ardoise.app.data.Gift.refresh(this)
        runCatching { fr.ardoise.app.data.ChristmasMidnight.schedule(this) }
        // Phone off or app closed at midnight: the Christmas wishes play at the first opening of the 25th.
        if (fr.ardoise.app.data.ChristmasMidnight.due(this)) fr.ardoise.app.data.ChristmasMidnight.launch(this)
        if (savedInstanceState == null) {
            vm.openRoute(intent?.getStringExtra(fr.ardoise.app.data.Notifier.EXTRA_ROUTE))
            vm.handleLink(intent?.data)
        }
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            ArdoiseTheme(settings) {
                val dark = LocalIsDark.current
                LaunchedEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ArdoiseApp(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.openRoute(intent.getStringExtra(fr.ardoise.app.data.Notifier.EXTRA_ROUTE))
        vm.handleLink(intent.data)
    }
}
