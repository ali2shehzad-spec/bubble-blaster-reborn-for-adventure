package com.example.neonpop.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Centralized Google AdMob Monetization Coordinator for Bubble Blaster.
 *
 * Ad Placements:
 * 1. Home Screen & All Levels: Persistent Anchored Adaptive Banner pinned cleanly at the bottom.
 * 2. Level Won: Rewarded Ad shown every time a level is won.
 * 3. Level Lost: Interstitial Ad shown every time the player loses a level.
 */
object AdMobManager {

    private const val TAG = "AdMobManager"
    private const val AD_WAIT_TIMEOUT_MS = 3500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isInitializing = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoadingInterstitial = false

    @Volatile
    private var interstitialRetryAttempt = 0

    private var interstitialRetryJob: Job? = null

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var isLoadingRewarded = false

    @Volatile
    private var rewardedRetryAttempt = 0

    private var rewardedRetryJob: Job? = null

    private var pendingWinRequest: PendingWinAdRequest? = null
    private var pendingWinTimeoutJob: Job? = null

    private var pendingLoseRequest: PendingLoseAdRequest? = null
    private var pendingLoseTimeoutJob: Job? = null

    private data class PendingWinAdRequest(
        val activity: Activity,
        val onPauseGameAudio: () -> Unit,
        val onResumeGameAudio: () -> Unit,
        val onRewardEarned: () -> Unit,
        val finishOnce: () -> Unit
    )

    private data class PendingLoseAdRequest(
        val activity: Activity,
        val onPauseGameAudio: () -> Unit,
        val onResumeGameAudio: () -> Unit,
        val finishOnce: () -> Unit
    )

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    private val _isRewardedReady = MutableStateFlow(false)
    val isRewardedReady: StateFlow<Boolean> = _isRewardedReady.asStateFlow()

    val pacingPolicy = AdPacingPolicy()

    fun initialize(context: Context) {
        if (isInitialized || isInitializing) return
        isInitializing = true
        val appContext = context.applicationContext
        scope.launch {
            try {
                MobileAds.initialize(appContext) {
                    isInitialized = true
                    isInitializing = false
                    _isSdkInitialized.value = true
                    preloadAll(appContext)
                }
            } catch (t: Throwable) {
                isInitializing = false
                Log.w(TAG, "MobileAds initialize skipped/unavailable: ${t.message}")
            }
        }
    }

    fun preloadAll(context: Context) {
        preloadRewarded(context)
        preloadInterstitial(context)
    }

    fun preloadInterstitial(context: Context) {
        if (!isInitialized || interstitialAd != null || isLoadingInterstitial) return
        val appContext = context.applicationContext
        isLoadingInterstitial = true
        interstitialRetryJob?.cancel()
        scope.launch {
            try {
                val adUnitId = appContext.getString(R.string.admob_interstitial_id)
                InterstitialAd.load(
                    appContext,
                    adUnitId,
                    AdRequest.Builder().build(),
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            interstitialAd = ad
                            isLoadingInterstitial = false
                            interstitialRetryAttempt = 0
                            Log.d(TAG, "Interstitial ad loaded and ready")
                            fulfillPendingLoseIfPossible()
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            interstitialAd = null
                            isLoadingInterstitial = false
                            Log.w(TAG, "Interstitial failed to load (${error.code}): ${error.message}")
                            handlePendingLoseWhenInterstitialFails()
                            scheduleInterstitialRetry(appContext)
                        }
                    }
                )
            } catch (t: Throwable) {
                isLoadingInterstitial = false
                Log.w(TAG, "Interstitial load skipped: ${t.message}")
            }
        }
    }

    fun preloadRewarded(context: Context) {
        if (!isInitialized || rewardedAd != null || isLoadingRewarded) return
        val appContext = context.applicationContext
        isLoadingRewarded = true
        rewardedRetryJob?.cancel()
        scope.launch {
            try {
                val adUnitId = appContext.getString(R.string.admob_rewarded_id)
                RewardedAd.load(
                    appContext,
                    adUnitId,
                    AdRequest.Builder().build(),
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            rewardedAd = ad
                            isLoadingRewarded = false
                            rewardedRetryAttempt = 0
                            _isRewardedReady.value = true
                            Log.d(TAG, "Rewarded ad loaded and ready")
                            fulfillPendingWinIfPossible()
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            rewardedAd = null
                            isLoadingRewarded = false
                            _isRewardedReady.value = false
                            Log.w(TAG, "Rewarded ad failed to load (${error.code}): ${error.message}")
                            handlePendingWinWhenRewardedFails()
                            scheduleRewardedRetry(appContext)
                        }
                    }
                )
            } catch (t: Throwable) {
                isLoadingRewarded = false
                _isRewardedReady.value = false
                Log.w(TAG, "Rewarded load skipped: ${t.message}")
            }
        }
    }

    private fun scheduleInterstitialRetry(appContext: Context) {
        if (interstitialAd != null || interstitialRetryAttempt >= 5) return
        val backoffMs = (2000L shl interstitialRetryAttempt.coerceAtMost(3)).coerceAtMost(16_000L)
        interstitialRetryAttempt++
        interstitialRetryJob?.cancel()
        interstitialRetryJob = scope.launch {
            delay(backoffMs)
            preloadInterstitial(appContext)
        }
    }

    private fun scheduleRewardedRetry(appContext: Context) {
        if (rewardedAd != null || rewardedRetryAttempt >= 5) return
        val backoffMs = (2000L shl rewardedRetryAttempt.coerceAtMost(3)).coerceAtMost(16_000L)
        rewardedRetryAttempt++
        rewardedRetryJob?.cancel()
        rewardedRetryJob = scope.launch {
            delay(backoffMs)
            preloadRewarded(appContext)
        }
    }

    fun onLevelWon() {
        pacingPolicy.recordLevelWin()
    }

    fun onLevelLost() {
        pacingPolicy.recordLevelLost()
    }

    /**
     * Shows a Rewarded Ad every time the player wins a level.
     * If the ad is still loading when tapped, briefly waits up to [AD_WAIT_TIMEOUT_MS] for load
     * completion, falling back to an already-loaded Interstitial only if Rewarded fails to fill.
     * Always invokes [onComplete] so navigation never stalls.
     */
    fun showRewardedAdOnLevelWin(
        activity: Activity?,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        onRewardEarned: () -> Unit = {},
        onComplete: () -> Unit
    ) {
        var completed = false
        fun finishOnce() {
            if (!completed) {
                completed = true
                onComplete()
            }
        }

        if (activity == null || activity.isFinishing || activity.isDestroyed || !isInitialized) {
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                initialize(activity)
            }
            finishOnce()
            return
        }

        val ad = rewardedAd
        if (ad != null) {
            presentRewardedOnWin(
                ad = ad,
                activity = activity,
                onPauseGameAudio = onPauseGameAudio,
                onResumeGameAudio = onResumeGameAudio,
                onRewardEarned = onRewardEarned,
                finishOnce = ::finishOnce
            )
            return
        }

        // Ad not ready yet: cancel any stale pending wait, trigger fresh preload, and wait briefly
        clearPendingWin()
        pendingWinRequest = PendingWinAdRequest(
            activity = activity,
            onPauseGameAudio = onPauseGameAudio,
            onResumeGameAudio = onResumeGameAudio,
            onRewardEarned = onRewardEarned,
            finishOnce = ::finishOnce
        )
        preloadRewarded(activity)
        preloadInterstitial(activity)

        pendingWinTimeoutJob = scope.launch {
            delay(AD_WAIT_TIMEOUT_MS)
            val pending = pendingWinRequest ?: return@launch
            clearPendingWin()
            val backupInterstitial = interstitialAd
            if (backupInterstitial != null && !pending.activity.isFinishing && !pending.activity.isDestroyed) {
                presentInterstitial(
                    ad = backupInterstitial,
                    activity = pending.activity,
                    onPauseGameAudio = pending.onPauseGameAudio,
                    onResumeGameAudio = pending.onResumeGameAudio,
                    finishOnce = pending.finishOnce
                )
            } else {
                pending.finishOnce()
            }
        }
    }

    /**
     * Shows an Interstitial Ad every time the player loses a level.
     * If the ad is still loading when tapped, briefly waits up to [AD_WAIT_TIMEOUT_MS] for load
     * completion, falling back to an already-loaded Rewarded Ad only if Interstitial fails to fill.
     * Always invokes [onComplete] so navigation never stalls.
     */
    fun showInterstitialOnLevelLose(
        activity: Activity?,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        onComplete: () -> Unit
    ) {
        var completed = false
        fun finishOnce() {
            if (!completed) {
                completed = true
                onComplete()
            }
        }

        if (activity == null || activity.isFinishing || activity.isDestroyed || !isInitialized) {
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                initialize(activity)
            }
            finishOnce()
            return
        }

        val ad = interstitialAd
        if (ad != null) {
            presentInterstitial(
                ad = ad,
                activity = activity,
                onPauseGameAudio = onPauseGameAudio,
                onResumeGameAudio = onResumeGameAudio,
                finishOnce = ::finishOnce
            )
            return
        }

        clearPendingLose()
        pendingLoseRequest = PendingLoseAdRequest(
            activity = activity,
            onPauseGameAudio = onPauseGameAudio,
            onResumeGameAudio = onResumeGameAudio,
            finishOnce = ::finishOnce
        )
        preloadInterstitial(activity)
        preloadRewarded(activity)

        pendingLoseTimeoutJob = scope.launch {
            delay(AD_WAIT_TIMEOUT_MS)
            val pending = pendingLoseRequest ?: return@launch
            clearPendingLose()
            val backupRewarded = rewardedAd
            if (backupRewarded != null && !pending.activity.isFinishing && !pending.activity.isDestroyed) {
                presentRewardedOnWin(
                    ad = backupRewarded,
                    activity = pending.activity,
                    onPauseGameAudio = pending.onPauseGameAudio,
                    onResumeGameAudio = pending.onResumeGameAudio,
                    onRewardEarned = {},
                    finishOnce = pending.finishOnce
                )
            } else {
                pending.finishOnce()
            }
        }
    }

    private fun clearPendingWin() {
        pendingWinTimeoutJob?.cancel()
        pendingWinTimeoutJob = null
        pendingWinRequest = null
    }

    private fun clearPendingLose() {
        pendingLoseTimeoutJob?.cancel()
        pendingLoseTimeoutJob = null
        pendingLoseRequest = null
    }

    private fun fulfillPendingWinIfPossible() {
        val pending = pendingWinRequest ?: return
        val ad = rewardedAd ?: return
        clearPendingWin()
        if (pending.activity.isFinishing || pending.activity.isDestroyed) {
            pending.finishOnce()
            return
        }
        presentRewardedOnWin(
            ad = ad,
            activity = pending.activity,
            onPauseGameAudio = pending.onPauseGameAudio,
            onResumeGameAudio = pending.onResumeGameAudio,
            onRewardEarned = pending.onRewardEarned,
            finishOnce = pending.finishOnce
        )
    }

    private fun handlePendingWinWhenRewardedFails() {
        val pending = pendingWinRequest ?: return
        val backupInterstitial = interstitialAd ?: return
        clearPendingWin()
        if (pending.activity.isFinishing || pending.activity.isDestroyed) {
            pending.finishOnce()
            return
        }
        presentInterstitial(
            ad = backupInterstitial,
            activity = pending.activity,
            onPauseGameAudio = pending.onPauseGameAudio,
            onResumeGameAudio = pending.onResumeGameAudio,
            finishOnce = pending.finishOnce
        )
    }

    private fun fulfillPendingLoseIfPossible() {
        val pending = pendingLoseRequest ?: return
        val ad = interstitialAd ?: return
        clearPendingLose()
        if (pending.activity.isFinishing || pending.activity.isDestroyed) {
            pending.finishOnce()
            return
        }
        presentInterstitial(
            ad = ad,
            activity = pending.activity,
            onPauseGameAudio = pending.onPauseGameAudio,
            onResumeGameAudio = pending.onResumeGameAudio,
            finishOnce = pending.finishOnce
        )
    }

    private fun handlePendingLoseWhenInterstitialFails() {
        val pending = pendingLoseRequest ?: return
        val backupRewarded = rewardedAd ?: return
        clearPendingLose()
        if (pending.activity.isFinishing || pending.activity.isDestroyed) {
            pending.finishOnce()
            return
        }
        presentRewardedOnWin(
            ad = backupRewarded,
            activity = pending.activity,
            onPauseGameAudio = pending.onPauseGameAudio,
            onResumeGameAudio = pending.onResumeGameAudio,
            onRewardEarned = {},
            finishOnce = pending.finishOnce
        )
    }

    private fun presentRewardedOnWin(
        ad: RewardedAd,
        activity: Activity,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        onRewardEarned: () -> Unit,
        finishOnce: () -> Unit
    ) {
        rewardedAd = null
        _isRewardedReady.value = false
        var rewardGranted = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                onPauseGameAudio()
                // Start preloading the next level's rewarded ad immediately while watching
                preloadRewarded(activity)
            }

            override fun onAdDismissedFullScreenContent() {
                onResumeGameAudio()
                preloadRewarded(activity)
                if (rewardGranted) {
                    onRewardEarned()
                }
                finishOnce()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.w(TAG, "Rewarded failed to show: ${adError.message}")
                onResumeGameAudio()
                preloadRewarded(activity)
                finishOnce()
            }
        }

        try {
            ad.show(activity) {
                rewardGranted = true
                pacingPolicy.recordRewardedAdWatched(SystemClock.elapsedRealtime())
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Rewarded show exception: ${t.message}")
            onResumeGameAudio()
            preloadRewarded(activity)
            finishOnce()
        }
    }

    private fun presentInterstitial(
        ad: InterstitialAd,
        activity: Activity,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        finishOnce: () -> Unit
    ) {
        interstitialAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                pacingPolicy.recordInterstitialShown(SystemClock.elapsedRealtime())
                onPauseGameAudio()
                // Start preloading the next interstitial immediately while showing
                preloadInterstitial(activity)
            }

            override fun onAdDismissedFullScreenContent() {
                onResumeGameAudio()
                preloadInterstitial(activity)
                finishOnce()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.w(TAG, "Interstitial failed to show: ${adError.message}")
                onResumeGameAudio()
                preloadInterstitial(activity)
                finishOnce()
            }
        }

        try {
            ad.show(activity)
        } catch (t: Throwable) {
            Log.w(TAG, "Interstitial show exception: ${t.message}")
            onResumeGameAudio()
            preloadInterstitial(activity)
            finishOnce()
        }
    }
}

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Persistent Anchored Adaptive Banner Ad pinned cleanly at the bottom across
 * the Home Screen and all playable Levels. Always reserves non-zero adaptive
 * dimensions so the AdView loads reliably, and retries automatically on transient failures.
 */
@Composable
fun HomeBannerAd(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val sdkReady by AdMobManager.isSdkInitialized.collectAsState()
    var isAdLoaded by remember { mutableStateOf(false) }
    var retryAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        if (!sdkReady) {
            AdMobManager.initialize(context)
        }
    }

    if (!sdkReady) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_banner_ad_container"),
        contentAlignment = Alignment.Center
    ) {
        val adWidthDp = maxWidth.value.toInt().coerceIn(320, 560)
        val hostContext = activity ?: context
        val adaptiveSize = remember(hostContext, adWidthDp) {
            try {
                AdSize.getLargeAnchoredAdaptiveBannerAdSize(hostContext, adWidthDp)
            } catch (_: Throwable) {
                AdSize.BANNER
            }
        }
        val minBannerHeightDp = adaptiveSize.height.coerceIn(50, 90).dp

        val adView = remember(hostContext, adaptiveSize) {
            try {
                AdView(hostContext).apply {
                    adUnitId = hostContext.getString(R.string.admob_banner_id)
                    setAdSize(adaptiveSize)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                    )
                    adListener = object : AdListener() {
                        override fun onAdLoaded() {
                            isAdLoaded = true
                            retryAttempt = 0
                            Log.d("AdMobManager", "Persistent banner loaded successfully")
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            isAdLoaded = false
                            Log.w("AdMobManager", "Persistent banner failed to load (${error.code}): ${error.message}")
                            retryAttempt = (retryAttempt + 1).coerceAtMost(8)
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w("AdMobManager", "Banner AdView creation error: ${t.message}")
                null
            }
        }

        var isDisposed by remember(adView) { mutableStateOf(false) }

        // Load ad AFTER AdView is created and laid out with full adaptive dimensions,
        // and keep retrying on transient no-fill / network hiccups so it works continuously.
        LaunchedEffect(adView, retryAttempt) {
            if (adView == null) return@LaunchedEffect
            if (retryAttempt > 0) {
                val backoffMs = (retryAttempt.coerceAtMost(5) * 5000L)
                delay(backoffMs)
            }
            adView.post {
                if (isDisposed) return@post
                try {
                    adView.loadAd(AdRequest.Builder().build())
                } catch (t: Throwable) {
                    Log.w("AdMobManager", "Banner loadAd error: ${t.message}")
                }
            }
        }

        DisposableEffect(adView, lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (isDisposed) return@LifecycleEventObserver
                when (event) {
                    Lifecycle.Event.ON_RESUME -> try { adView?.resume() } catch (_: Throwable) {}
                    Lifecycle.Event.ON_PAUSE -> try { adView?.pause() } catch (_: Throwable) {}
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                isDisposed = true
                lifecycleOwner.lifecycle.removeObserver(observer)
                try {
                    (adView?.parent as? ViewGroup)?.removeView(adView)
                    adView?.destroy()
                } catch (_: Throwable) {}
            }
        }

        if (adView != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF070414))
                    .padding(top = 2.dp, bottom = 2.dp)
            ) {
                if (isAdLoaded) {
                    Text(
                        text = "SPONSORED",
                        color = Color.White.copy(alpha = 0.35f),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = minBannerHeightDp)
                        .heightIn(min = minBannerHeightDp, max = 120.dp)
                ) {
                    AndroidView(
                        factory = { parentCtx ->
                            FrameLayout(parentCtx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                )
                                (adView.parent as? ViewGroup)?.removeView(adView)
                                addView(adView)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
