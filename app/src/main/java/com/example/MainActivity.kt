package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.neonpop.ads.AdMobManager
import com.example.neonpop.ads.HomeBannerAd
import com.example.neonpop.ads.findActivity
import com.example.neonpop.game.GameViewModel
import com.example.neonpop.model.GameScreen
import com.example.neonpop.network.NetworkMonitor
import com.example.neonpop.ui.AchievementsScreen
import com.example.neonpop.ui.CosmeticsShopScreen
import com.example.neonpop.ui.DailyChallengeScreen
import com.example.neonpop.ui.GamePlayScreen
import com.example.neonpop.ui.HomeScreen
import com.example.neonpop.ui.LevelCompleteDialog
import com.example.neonpop.ui.LevelFailedDialog
import com.example.neonpop.ui.NoInternetOverlay
import com.example.neonpop.ui.SkinColourScreen
import com.example.neonpop.ui.PauseDialog
import com.example.neonpop.ui.SettingsDialog
import com.example.neonpop.ui.WorldMapScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private val gameViewModel: GameViewModel by viewModels()
    private lateinit var networkMonitor: NetworkMonitor

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        networkMonitor = NetworkMonitor(this)
        if (networkMonitor.isConnected.value) {
            AdMobManager.initialize(this)
        }

        // Global crash guard to ensure application resilience against sudden crashes
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("CrashGuard", "Intercepted uncaught error on thread ${thread.name}: ${throwable.message}", throwable)
            try {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    try {
                        gameViewModel.navigateTo(GameScreen.HOME)
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }

        setContent {
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF070414)
                ) {
                    NeonPopApp(
                        viewModel = gameViewModel,
                        networkMonitor = networkMonitor
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        networkMonitor.refreshStatus()
        if (networkMonitor.isConnected.value) {
            gameViewModel.resumeGameLoop()
            gameViewModel.soundEngine.setOfflineAudioPaused(false)
            if (gameViewModel.saveManager.musicEnabled) {
                gameViewModel.soundEngine.startDynamicMusic()
            }
        } else {
            gameViewModel.pauseGameLoop()
            gameViewModel.soundEngine.setOfflineAudioPaused(true)
        }
    }

    override fun onPause() {
        super.onPause()
        gameViewModel.pauseGameLoop()
        gameViewModel.soundEngine.stopDynamicMusic()
    }

    override fun onDestroy() {
        if (::networkMonitor.isInitialized) {
            networkMonitor.stop()
        }
        super.onDestroy()
    }
}

@Composable
fun NeonPopApp(
    viewModel: GameViewModel,
    networkMonitor: NetworkMonitor
) {
    val uiState by viewModel.uiState.collectAsState()
    val isOnline by networkMonitor.isConnected.collectAsState()
    val isCheckingConnection by networkMonitor.isChecking.collectAsState()
    val context = LocalContext.current
    val activity = context.findActivity()

    LaunchedEffect(isOnline) {
        if (isOnline) {
            viewModel.soundEngine.setOfflineAudioPaused(false)
            viewModel.resumeGameLoop()
            AdMobManager.initialize(context)
            AdMobManager.preloadAll(context)
        } else {
            viewModel.pauseGameLoop()
            viewModel.soundEngine.setOfflineAudioPaused(true)
        }
    }

    // Handle Android system back gesture properly when online
    BackHandler(enabled = isOnline && uiState.currentScreen != GameScreen.HOME) {
        when (uiState.currentScreen) {
            GameScreen.PLAYING -> viewModel.navigateTo(GameScreen.PAUSED)
            GameScreen.PAUSED -> viewModel.navigateTo(GameScreen.PLAYING)
            GameScreen.LEVEL_COMPLETE -> {
                AdMobManager.showRewardedAdOnLevelWin(
                    activity = activity,
                    onPauseGameAudio = { viewModel.soundEngine.setAdAudioPaused(true) },
                    onResumeGameAudio = { viewModel.soundEngine.setAdAudioPaused(false) },
                    onComplete = { viewModel.navigateTo(GameScreen.HOME) }
                )
            }
            GameScreen.LEVEL_FAILED -> {
                AdMobManager.showInterstitialOnLevelLose(
                    activity = activity,
                    onPauseGameAudio = { viewModel.soundEngine.setAdAudioPaused(true) },
                    onResumeGameAudio = { viewModel.soundEngine.setAdAudioPaused(false) },
                    onComplete = { viewModel.navigateTo(GameScreen.HOME) }
                )
            }
            else -> viewModel.navigateTo(GameScreen.HOME)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF070414))) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .let { mod ->
                        if (isOnline) mod.consumeWindowInsets(WindowInsets.navigationBars) else mod
                    }
            ) {
                when (uiState.currentScreen) {
                    GameScreen.HOME -> HomeScreen(viewModel = viewModel)
                    GameScreen.WORLD_MAP -> WorldMapScreen(viewModel = viewModel)
                    GameScreen.PLAYING -> GamePlayScreen(viewModel = viewModel)
                    GameScreen.PAUSED -> {
                        GamePlayScreen(viewModel = viewModel)
                        PauseDialog(viewModel = viewModel)
                    }
                    GameScreen.LEVEL_COMPLETE -> {
                        GamePlayScreen(viewModel = viewModel)
                        LevelCompleteDialog(viewModel = viewModel)
                    }
                    GameScreen.LEVEL_FAILED -> {
                        GamePlayScreen(viewModel = viewModel)
                        LevelFailedDialog(viewModel = viewModel)
                    }
                    GameScreen.COSMETICS -> CosmeticsShopScreen(viewModel = viewModel)
                    GameScreen.SKIN_COLOUR -> SkinColourScreen(viewModel = viewModel)
                    GameScreen.ACHIEVEMENTS -> AchievementsScreen(viewModel = viewModel)
                    GameScreen.DAILY_CHALLENGE -> DailyChallengeScreen(viewModel = viewModel)
                    GameScreen.SETTINGS -> SettingsDialog(viewModel = viewModel)
                }
            }

            if (isOnline) {
                HomeBannerAd(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF070414))
                        .navigationBarsPadding()
                )
            }
        }

        if (!isOnline) {
            NoInternetOverlay(
                equippedSkinColourId = uiState.equippedSkinColourId,
                isChecking = isCheckingConnection,
                onRetry = { networkMonitor.verifyConnectionAsync() }
            )
        }
    }
}
