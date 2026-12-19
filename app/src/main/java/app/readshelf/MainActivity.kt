package app.readshelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.readshelf.ui.AppViewModel
import app.readshelf.ui.ReadShelfNav
import app.readshelf.ui.theme.ReadShelfTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appearance by vm.appearance.collectAsState()
            ReadShelfTheme(appearance) { ReadShelfNav(vm) }
        }
    }
}
