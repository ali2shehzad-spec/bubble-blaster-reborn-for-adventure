package com.example.neonpop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.neonpop.ads.AdMobManager
import com.example.neonpop.ads.findActivity
import com.example.neonpop.game.GameViewModel
import com.example.neonpop.model.GameScreen
import com.example.neonpop.model.MascotMood

@Composable
fun LevelFailedDialog(
    viewModel: GameViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val levelNum = uiState.levelConfig.levelNumber
    val context = LocalContext.current
    val activity = context.findActivity()
    var isProcessingAd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        AdMobManager.preloadAll(context)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF150B20),
            border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFFF5252).copy(alpha = 0.8f)),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth(0.88f)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Bubble Dragon mascot shocked
                val skinColor = com.example.neonpop.data.SkinColourDatabase.getSkinColour(uiState.equippedSkinColourId).color
                BubbleDragonCharacterView(
                    skinColor = skinColor,
                    aimAngleRad = -1.57f,
                    mood = MascotMood.SHOCKED,
                    size = 115.dp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "ALMOST THERE!",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Out of shots on Level $levelNum",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp
                )

                Spacer(modifier = Modifier.height(22.dp))

                // Play Level Again Button (shows Interstitial Ad on level loss)
                Button(
                    enabled = !isProcessingAd,
                    onClick = {
                        if (isProcessingAd) return@Button
                        isProcessingAd = true
                        AdMobManager.showInterstitialOnLevelLose(
                            activity = activity,
                            onPauseGameAudio = { viewModel.soundEngine.setAdAudioPaused(true) },
                            onResumeGameAudio = { viewModel.soundEngine.setAdAudioPaused(false) },
                            onComplete = {
                                isProcessingAd = false
                                viewModel.startLevel(levelNum, uiState.gameMode)
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("fail_play_again_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFDE00)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.Black)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isProcessingAd) "LOADING AD..." else "PLAY LEVEL AGAIN",
                            color = Color.Black,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Home Button (shows Interstitial Ad on level loss)
                OutlinedButton(
                    enabled = !isProcessingAd,
                    onClick = {
                        if (isProcessingAd) return@OutlinedButton
                        isProcessingAd = true
                        AdMobManager.showInterstitialOnLevelLose(
                            activity = activity,
                            onPauseGameAudio = { viewModel.soundEngine.setAdAudioPaused(true) },
                            onResumeGameAudio = { viewModel.soundEngine.setAdAudioPaused(false) },
                            onComplete = {
                                isProcessingAd = false
                                viewModel.navigateTo(GameScreen.HOME)
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("fail_home_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Home, contentDescription = "Home", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("BACK TO HOME", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
        }
    }
}
