package com.example.neonpop.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Centralized Google AdMob Monetization Coordinator for Bubble Blaster.
 *
 * Ad Placements:
 * 1. Home Screen: Anchored Adaptive Banner pinned cleanly at the bottom.
 * 2. Level Failed: Opt-in Rewarded Ad ("Watch Ad: +5 Shots & +25 Coins").
 * 3. Level Won: Smart, frequency-capped Interstitial Ad at natural round transitions.
 */
object AdMobManager {

    private const val TAG = "AdMobManager"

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
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var isLoadingRewarded = false

    private val _isSdkInitialized = MutableStateFlow(false)
    val isSdkInitialized: StateFlow<Boolean> = _isSdkInitialized.asStateFlow()

    private val _isRewardedReady = MutableStateFlow(false)
    val isRewardedReady: StateFlow<Boolean> = _isRewardedReady.asStateFlow()

    val pacingPolicy = AdPacingPolicy()

    fun initialize(context: Context) {
        if (isInitialized || isInitializing) return
        isInitializing = true
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MobileAds.initialize(appContext) {
                    isInitialized = true
                    isInitializing = false
                    _isSdkInitialized.value = true
                    scope.launch {
                        preloadInterstitial(appContext)
                        preloadRewarded(appContext)
                    }
                }
            } catch (t: Throwable) {
                isInitializing = false
                Log.w(TAG, "MobileAds initialize skipped/unavailable: ${t.message}")
            }
        }
    }

    fun preloadInterstitial(context: Context) {
        if (!isInitialized || interstitialAd != null || isLoadingInterstitial) return
        val appContext = context.applicationContext
        isLoadingInterstitial = true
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
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                        isLoadingInterstitial = false
                        Log.d(TAG, "Interstitial failed to load: ${error.message}")
                    }
                }
            )
        } catch (t: Throwable) {
            isLoadingInterstitial = false
            Log.w(TAG, "Interstitial load skipped: ${t.message}")
        }
    }

    fun preloadRewarded(context: Context) {
        if (!isInitialized || rewardedAd != null || isLoadingRewarded) return
        val appContext = context.applicationContext
        isLoadingRewarded = true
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
                        _isRewardedReady.value = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedAd = null
                        isLoadingRewarded = false
                        _isRewardedReady.value = false
                        Log.d(TAG, "Rewarded ad failed to load: ${error.message}")
                    }
                }
            )
        } catch (t: Throwable) {
            isLoadingRewarded = false
            _isRewardedReady.value = false
            Log.w(TAG, "Rewarded load skipped: ${t.message}")
        }
    }

    fun onLevelWon() {
        pacingPolicy.recordLevelWin()
    }

    /**
     * Shows an Interstitial Ad on a natural transition after winning a level,
     * only if the pacing policy permits it and an ad is ready. Always invokes [onComplete]
     * whether the ad shows, fails, or is skipped by pacing rules.
     */
    fun maybeShowInterstitialOnLevelWin(
        activity: Activity?,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        onComplete: () -> Unit
    ) {
        val nowMs = SystemClock.elapsedRealtime()
        val ad = interstitialAd
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onComplete()
            return
        }

        if (!pacingPolicy.shouldShowInterstitialOnWin(nowMs) || ad == null) {
            if (ad == null) preloadInterstitial(activity)
            onComplete()
            return
        }

        interstitialAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                pacingPolicy.recordInterstitialShown(SystemClock.elapsedRealtime())
                onPauseGameAudio()
            }

            override fun onAdDismissedFullScreenContent() {
                onResumeGameAudio()
                preloadInterstitial(activity)
                onComplete()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                onResumeGameAudio()
                preloadInterstitial(activity)
                onComplete()
            }
        }

        try {
            ad.show(activity)
        } catch (t: Throwable) {
            Log.w(TAG, "Interstitial show failed: ${t.message}")
            onResumeGameAudio()
            preloadInterstitial(activity)
            onComplete()
        }
    }

    /**
     * Shows an opt-in Rewarded Ad when the player loses a level and chooses to watch
     * for +5 extra shots and +25 bonus coins.
     */
    fun showRewardedAd(
        activity: Activity?,
        onPauseGameAudio: () -> Unit,
        onResumeGameAudio: () -> Unit,
        onRewardEarned: () -> Unit,
        onNotReadyOrFailed: () -> Unit = {}
    ) {
        val ad = rewardedAd
        if (activity == null || activity.isFinishing || activity.isDestroyed || ad == null) {
            activity?.let { preloadRewarded(it) }
            onNotReadyOrFailed()
            return
        }

        rewardedAd = null
        _isRewardedReady.value = false
        var rewardGranted = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                onPauseGameAudio()
            }

            override fun onAdDismissedFullScreenContent() {
                onResumeGameAudio()
                preloadRewarded(activity)
                if (rewardGranted) {
                    onRewardEarned()
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                onResumeGameAudio()
                preloadRewarded(activity)
                onNotReadyOrFailed()
            }
        }

        try {
            ad.show(activity) {
                rewardGranted = true
                pacingPolicy.recordRewardedAdWatched(SystemClock.elapsedRealtime())
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Rewarded show failed: ${t.message}")
            onResumeGameAudio()
            preloadRewarded(activity)
            onNotReadyOrFailed()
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
 * Anchored Adaptive Banner Ad for the bottom of the Home Screen.
 * Collapses cleanly when offline or failed to avoid blank spaces or accidental clicks.
 */
@Composable
fun HomeBannerAd(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sdkReady by AdMobManager.isSdkInitialized.collectAsState()
    var isAdLoaded by remember { mutableStateOf(false) }

    if (!sdkReady) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_banner_ad_container"),
        contentAlignment = Alignment.Center
    ) {
        val adWidthDp = maxWidth.value.toInt().coerceIn(320, 560)
        val adView = remember(adWidthDp) {
            try {
                AdView(context).apply {
                    adUnitId = context.getString(R.string.admob_banner_id)
                    setAdSize(
                        AdSize.getLargeAnchoredAdaptiveBannerAdSize(
                            context,
                            adWidthDp
                        )
                    )
                    adListener = object : AdListener() {
                        override fun onAdLoaded() {
                            isAdLoaded = true
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            isAdLoaded = false
                        }
                    }
                    loadAd(AdRequest.Builder().build())
                }
            } catch (_: Throwable) {
                null
            }
        }

        DisposableEffect(adView, lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> try { adView?.resume() } catch (_: Throwable) {}
                    Lifecycle.Event.ON_PAUSE -> try { adView?.pause() } catch (_: Throwable) {}
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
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
                    .heightIn(max = if (isAdLoaded) 160.dp else 0.dp)
                    .background(Color(0xFF070414))
                    .padding(top = if (isAdLoaded) 4.dp else 0.dp, bottom = if (isAdLoaded) 2.dp else 0.dp)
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
                Box(contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = {
                            (adView.parent as? ViewGroup)?.removeView(adView)
                            adView
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
