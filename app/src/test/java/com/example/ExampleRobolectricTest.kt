package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.neonpop.data.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Bubble Blaster: Dragon Pop", appName)
  }

  @Test
  fun `test save manager persistence defaults`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val saveManager = SaveManager(context)
    assertEquals(1, saveManager.currentUnlockedLevel)
    assertNotNull(saveManager.coins)
  }

  @Test
  fun `test player completing 50 levels with 500 coins can restart from level 1 and earn coins`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val saveManager = SaveManager(context)
    saveManager.currentUnlockedLevel = 51 // 50 levels completed
    saveManager.coins = 500
    assertEquals(500, saveManager.coins)
    assertEquals(50, saveManager.completedLevelsCount)

    // Player chooses to start again from Level 1
    saveManager.selectLevel(1)
    assertEquals(1, saveManager.selectedPlayLevel)
    // 50 levels remain unlocked
    assertEquals(true, saveManager.isLevelUnlocked(1))
    assertEquals(true, saveManager.isLevelUnlocked(50))

    // Player wins level 1 and earns +10 coins
    saveManager.coins += 10
    assertEquals(510, saveManager.coins)
  }

  @Test
  fun `test anti-cheat in-memory secure int and save signature verification`() {
    val secInt = com.example.neonpop.security.AntiCheatGuard.SecureInt(100)
    assertEquals(100, secInt.get())
    secInt.add(50)
    assertEquals(150, secInt.get())

    // Aim angle sanitization prevents illegal downward/backward shots
    val illegalDownward = 1.0f // positive radians is downward
    val sanitized = com.example.neonpop.security.AntiCheatGuard.sanitizeAimAngle(illegalDownward)
    org.junit.Assert.assertTrue(sanitized < 0f)

    // Level skip validation prevents jumping directly to locked levels
    val clampedLevel = com.example.neonpop.security.AntiCheatGuard.validateLevelSelect(250, 5)
    assertEquals(5, clampedLevel)

    // Save integrity signature verification
    val sig = com.example.neonpop.security.AntiCheatGuard.computeSaveSignature(10, 100, 500, 0)
    val isValid = com.example.neonpop.security.AntiCheatGuard.verifySaveIntegrity(10, 100, 500, 0, sig)
    org.junit.Assert.assertTrue(isValid)

    // Forged values fail signature check
    val isForgedValid = com.example.neonpop.security.AntiCheatGuard.verifySaveIntegrity(10, 999999, 500, 0, sig)
    org.junit.Assert.assertFalse(isForgedValid)
  }

  @Test
  fun `test crash-proof physics boundary safe checks`() {
    val physics = com.example.neonpop.physics.HexGridPhysics(maxRows = 16, evenCols = 8, oddCols = 7)
    val grid: Array<Array<com.example.neonpop.model.BubbleCell?>> = Array(16) { arrayOfNulls(8) }

    // Test out of bounds access doesn't throw ArrayIndexOutOfBoundsException
    val safeCell = physics.getCellSafe(grid, 99, 99)
    org.junit.Assert.assertNull(safeCell)

    val safeNegative = physics.getCellSafe(grid, -1, -5)
    org.junit.Assert.assertNull(safeNegative)

    // Test finding hits with empty grid doesn't crash
    val hit = physics.findHitBubble(100f, 100f, 30f, 0f, 100f, grid)
    org.junit.Assert.assertNull(hit)

    // Test floating clusters with empty grid returns empty set without crashing
    val clusters = physics.findFloatingClusters(grid)
    org.junit.Assert.assertTrue(clusters.isEmpty())
  }

  @Test
  fun `test achievement coin reward full claiming without truncation`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val saveManager = SaveManager(context)
    val initialCoins = saveManager.coins

    // Unlock and claim boss_slayer achievement (500 coins)
    saveManager.unlockAchievement("boss_slayer")
    val reward = saveManager.claimAchievement("boss_slayer")
    assertEquals(500, reward)
    assertEquals(initialCoins + 500, saveManager.coins)

    // Cannot double claim
    val doubleReward = saveManager.claimAchievement("boss_slayer")
    assertEquals(0, doubleReward)
  }

  @Test
  fun `test continue with extra shots flow in ViewModel`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)

    viewModel.startLevel(1, com.example.neonpop.model.GameMode.CLASSIC)
    val initialShots = viewModel.uiState.value.shotsRemaining

    // Purchase +5 shots continue
    viewModel.continueWithExtraShots(5)
    assertEquals(initialShots + 5, viewModel.uiState.value.shotsRemaining)
    assertEquals(com.example.neonpop.model.GameScreen.PLAYING, viewModel.uiState.value.currentScreen)
  }

  @Test
  fun `test user settings persistence`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val saveManager = SaveManager(context)

    saveManager.sfxEnabled = false
    saveManager.musicEnabled = false
    saveManager.hapticsEnabled = false
    saveManager.masterVolume = 0.5f

    // New instance reads persisted values
    val reloaded = SaveManager(context)
    assertEquals(false, reloaded.sfxEnabled)
    assertEquals(false, reloaded.musicEnabled)
    assertEquals(false, reloaded.hapticsEnabled)
    assertEquals(0.5f, reloaded.masterVolume, 0.01f)
  }

  @Test
  fun `test shot limits across progression in ViewModel`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    // Unlock all levels in saveManager so AntiCheatGuard permits testing all levels
    viewModel.saveManager.currentUnlockedLevel = 300

    // Level <= 15: 10 shots
    viewModel.startLevel(1, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(10, viewModel.uiState.value.shotsRemaining)
    viewModel.startLevel(15, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(10, viewModel.uiState.value.shotsRemaining)

    // Level 16..25: 20 shots
    viewModel.startLevel(16, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(20, viewModel.uiState.value.shotsRemaining)
    viewModel.startLevel(25, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(20, viewModel.uiState.value.shotsRemaining)

    // After Level 25 (26+): 30 shots
    viewModel.startLevel(26, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(30, viewModel.uiState.value.shotsRemaining)
    viewModel.startLevel(50, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(30, viewModel.uiState.value.shotsRemaining)
    viewModel.startLevel(300, com.example.neonpop.model.GameMode.CLASSIC)
    assertEquals(30, viewModel.uiState.value.shotsRemaining)
  }

  @Test
  fun `test coins persist across game close and update on skin purchase`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val saveManager = SaveManager(context)
    saveManager.coins = 200000

    // Simulate player closing game and opening it after half an hour
    val reloadedSave = SaveManager(context)
    assertEquals(200000, reloadedSave.coins)

    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    assertEquals(200000, viewModel.saveManager.coins)

    // Purchase skin #500 (from tier after 500 priced at 120,000 coins)
    val success500 = viewModel.buySkinColour(500, 120000)
    assertTrue(success500)
    assertEquals(80000, viewModel.saveManager.coins)
    assertTrue(viewModel.saveManager.isSkinColourUnlocked(500))

    // Purchase skin #1 (from first 500 tier priced at 60,000 coins)
    val success1 = viewModel.buySkinColour(1, 60000)
    assertTrue(success1)
    assertEquals(20000, viewModel.saveManager.coins)
    assertTrue(viewModel.saveManager.isSkinColourUnlocked(1))

    // Close game and reopen again: coins remain exactly 20,000
    val finalSave = SaveManager(context)
    assertEquals(20000, finalSave.coins)
    assertTrue(finalSave.isSkinColourUnlocked(500))
    assertTrue(finalSave.isSkinColourUnlocked(1))
  }

  @Test
  fun `test play level again restarts same level and awards 10 coins every replay`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    viewModel.saveManager.currentUnlockedLevel = 10
    viewModel.saveManager.coins = 100

    // Start level 5 and simulate losing (LEVEL_FAILED), then pressing PLAY LEVEL AGAIN
    viewModel.startLevel(5, com.example.neonpop.model.GameMode.CLASSIC)
    val onLevelLost = viewModel.javaClass.getDeclaredMethod("onLevelLost").apply { isAccessible = true }
    onLevelLost.invoke(viewModel)
    assertEquals(com.example.neonpop.model.GameScreen.LEVEL_FAILED, viewModel.uiState.value.currentScreen)

    // Pressing PLAY LEVEL AGAIN restarts the exact same level 5
    viewModel.startLevel(viewModel.uiState.value.levelConfig.levelNumber, viewModel.uiState.value.gameMode)
    assertEquals(com.example.neonpop.model.GameScreen.PLAYING, viewModel.uiState.value.currentScreen)
    assertEquals(5, viewModel.uiState.value.levelConfig.levelNumber)
    assertEquals(10, viewModel.uiState.value.shotsRemaining)

    // Replay and win the exact same level 5 three times: player receives +10 coins every time
    val onLevelWon = viewModel.javaClass.getDeclaredMethod("onLevelWon").apply { isAccessible = true }
    repeat(3) { attempt ->
      val levelToReplay = viewModel.uiState.value.levelConfig.levelNumber
      assertEquals(5, levelToReplay)
      onLevelWon.invoke(viewModel)
      assertEquals(com.example.neonpop.model.GameScreen.LEVEL_COMPLETE, viewModel.uiState.value.currentScreen)
      assertEquals(10, viewModel.uiState.value.levelCoinsEarned)
      assertEquals(100 + (attempt + 1) * 10, viewModel.saveManager.coins)
      assertEquals(100 + (attempt + 1) * 10, viewModel.uiState.value.totalCoins)

      // Pressing PLAY LEVEL AGAIN on LEVEL_COMPLETE restarts the same level
      viewModel.startLevel(viewModel.uiState.value.levelConfig.levelNumber, viewModel.uiState.value.gameMode)
      assertEquals(com.example.neonpop.model.GameScreen.PLAYING, viewModel.uiState.value.currentScreen)
      assertEquals(5, viewModel.uiState.value.levelConfig.levelNumber)
    }
  }

  @Test
  fun `test clearing all bubbles finishes and wins levels 20 40 80 105 and all objectives`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    viewModel.saveManager.currentUnlockedLevel = 300

    val checkLevelProgress = viewModel.javaClass.getDeclaredMethod("checkLevelProgress").apply { isAccessible = true }
    val spawnLightningClear = viewModel.javaClass.getDeclaredMethod(
      "spawnLightningClear",
      Int::class.javaPrimitiveType,
      Float::class.javaPrimitiveType,
      Float::class.javaPrimitiveType
    ).apply { isAccessible = true }

    // Test Boss levels (20, 40, 80) and Score Target level (105) plus a Rescue Stars level (7)
    val testLevels = listOf(20, 40, 80, 105, 7)
    for (lvl in testLevels) {
      viewModel.startLevel(lvl, com.example.neonpop.model.GameMode.CLASSIC)
      // Simulate all bubbles on screen being blasted
      for (r in viewModel.grid.indices) {
        viewModel.grid[r].fill(null)
      }
      checkLevelProgress.invoke(viewModel)
      assertEquals(
        "Level $lvl should finish with LEVEL_COMPLETE when all bubbles are blasted",
        com.example.neonpop.model.GameScreen.LEVEL_COMPLETE,
        viewModel.uiState.value.currentScreen
      )
    }

    // Also verify Lightning booster clearing row 0 drops floating bubbles below and finishes level 20
    viewModel.startLevel(20, com.example.neonpop.model.GameMode.CLASSIC)
    spawnLightningClear.invoke(viewModel, 0, 500f, 200f)
    assertEquals(
      "Clearing row 0 with Laser drops remaining clusters and finishes level 20",
      com.example.neonpop.model.GameScreen.LEVEL_COMPLETE,
      viewModel.uiState.value.currentScreen
    )
  }

  @Test
  fun `test continuous music engine lifecycle across home and gameplay`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)

    assertTrue(viewModel.saveManager.musicEnabled)
    assertTrue(viewModel.soundEngine.musicEnabled)

    // Navigate between Home, Gameplay, Pause, Settings, and back to Home without errors
    viewModel.soundEngine.startDynamicMusic()
    viewModel.startLevel(1, com.example.neonpop.model.GameMode.CLASSIC)
    viewModel.soundEngine.setFeverMusic(true)
    viewModel.soundEngine.setFeverMusic(false)
    viewModel.navigateTo(com.example.neonpop.model.GameScreen.PAUSED)
    viewModel.navigateTo(com.example.neonpop.model.GameScreen.HOME)

    // Toggle music off and back on, and adjust master volume
    viewModel.soundEngine.musicEnabled = false
    viewModel.soundEngine.musicEnabled = true
    viewModel.soundEngine.masterVolume = 0.7f
    viewModel.soundEngine.stopDynamicMusic()
  }

  @Test
  fun `test win rewarded ad and lose interstitial ad fallbacks work safely`() {
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    viewModel.saveManager.coins = 100

    viewModel.startLevel(3, com.example.neonpop.model.GameMode.CLASSIC)
    val onLevelWon = viewModel.javaClass.getDeclaredMethod("onLevelWon").apply { isAccessible = true }
    onLevelWon.invoke(viewModel)
    assertEquals(com.example.neonpop.model.GameScreen.LEVEL_COMPLETE, viewModel.uiState.value.currentScreen)
    assertEquals(110, viewModel.saveManager.coins) // +10 level win coins only
    assertEquals(10, viewModel.uiState.value.levelCoinsEarned)

    // Simulate losing a level -> updates loss counter cleanly
    val onLevelLost = viewModel.javaClass.getDeclaredMethod("onLevelLost").apply { isAccessible = true }
    onLevelLost.invoke(viewModel)
    assertEquals(com.example.neonpop.model.GameScreen.LEVEL_FAILED, viewModel.uiState.value.currentScreen)

    // Verify AdMob IDs resolve from resources cleanly
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("ca-app-pub-4786309920176153~5057901779", context.getString(R.string.admob_app_id))
    assertEquals("ca-app-pub-4786309920176153/6562875939", context.getString(R.string.admob_banner_id))
    assertEquals("ca-app-pub-4786309920176153/8366591399", context.getString(R.string.admob_interstitial_id))
    assertEquals("ca-app-pub-4786309920176153/9596233389", context.getString(R.string.admob_rewarded_id))

    // Win Rewarded Ad fallback safely executes onComplete when no Activity/ad is present
    var winProceeded = false
    com.example.neonpop.ads.AdMobManager.showRewardedAdOnLevelWin(
      activity = null,
      onPauseGameAudio = {},
      onResumeGameAudio = {},
      onRewardEarned = {},
      onComplete = { winProceeded = true }
    )
    assertTrue(winProceeded)

    // Lose Interstitial Ad fallback safely executes onComplete when no Activity/ad is present
    var loseProceeded = false
    com.example.neonpop.ads.AdMobManager.showInterstitialOnLevelLose(
      activity = null,
      onPauseGameAudio = {},
      onResumeGameAudio = {},
      onComplete = { loseProceeded = true }
    )
    assertTrue(loseProceeded)
  }

  @Test
  fun `test network monitor enforces validated internet and handles offline state safely`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val shadowCm = org.robolectric.Shadows.shadowOf(cm)

    // 1. Offline: no active network -> blocked
    shadowCm.setDefaultNetworkActive(false)
    val network = cm.activeNetwork
    if (network != null) {
      val caps = cm.getNetworkCapabilities(network)
      if (caps != null) {
        val shadowCaps = org.robolectric.Shadows.shadowOf(caps)
        shadowCaps.removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowCaps.removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
      }
    }

    val monitor = com.example.neonpop.network.NetworkMonitor(context)
    org.junit.Assert.assertFalse(monitor.checkConnectivityNow())
    org.junit.Assert.assertFalse(monitor.isConnected.value)

    // 2. Validated Internet restored -> allowed
    val active = cm.activeNetwork
    if (active != null) {
      val caps = org.robolectric.Shadows.shadowOf(cm.getNetworkCapabilities(active))
      caps.addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
      caps.addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
      monitor.refreshStatus()
      assertTrue(monitor.checkConnectivityNow())
      assertTrue(monitor.isConnected.value)
    }

    // 3. Offline audio pause/resume toggles cleanly without exceptions
    val application = ApplicationProvider.getApplicationContext<android.app.Application>()
    val viewModel = com.example.neonpop.game.GameViewModel(application)
    viewModel.soundEngine.setOfflineAudioPaused(true)
    viewModel.soundEngine.setOfflineAudioPaused(false)
    monitor.stop()
  }
}
