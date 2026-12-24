package io.github.aaa0820.audiobook

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.aaa0820.audiobook.ui.AppRoot
import io.github.aaa0820.audiobook.ui.AppTheme
import io.github.aaa0820.audiobook.ui.AppViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel()
            // 深色模式设置（跟随系统/浅/深）驱动全 App 主题
            AppTheme(vm.settings.themeMode) {
                AppRoot(vm)
            }
        }
    }
}
