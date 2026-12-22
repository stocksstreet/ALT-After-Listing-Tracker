package com.stocksstreet.alt

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: IpoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        setContent { AltTheme(vm.themeMode) { App(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.reload()
    }

    override fun onStart() {
        super.onStart()
        vm.startAutoRefresh()
    }

    override fun onStop() {
        vm.stopAutoRefresh()
        super.onStop()
    }
}

/** Returns a function that asks for the notification permission (Android 13+) if it isn't granted yet. */
@Composable
fun rememberNotifRequester(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember {
        {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
fun App(vm: IpoViewModel) {
    val snack = remember { SnackbarHostState() }
    val requestNotif = rememberNotifRequester()
    var showSplash by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(1800)
        showSplash = false
    }
    LaunchedEffect(vm.status) {
        vm.status?.let {
            snack.showSnackbar(it)
            vm.status = null
        }
    }

    val selected = vm.ipos.firstOrNull { it.id == vm.selectedId }
    BackHandler(enabled = selected != null && !showSplash) { vm.selectedId = null }

    Crossfade(targetState = showSplash, label = "splash") { splash ->
        when {
            splash -> SplashScreen()
            selected != null -> DetailScreen(vm, selected, snack, requestNotif)
            else -> HomeScreen(vm, snack, requestNotif)
        }
    }
}
