package io.github.tanukisms.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.tanukisms.app.ui.MainViewModel
import io.github.tanukisms.app.ui.TanukiApp
import io.github.tanukisms.app.ui.theme.TanukiTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as TanukiSmsApplication
        MainViewModel.Factory(app.repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TanukiTheme {
                TanukiApp(viewModel = viewModel)
            }
        }
    }
}
