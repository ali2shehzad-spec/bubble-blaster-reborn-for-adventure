package com.example.neonpop.ads

/**
 * Pure, testable ad pacing & tracking policy.
 *
 * Current monetization configuration:
 * 1. Home Screen: Anchored Adaptive Banner.
 * 2. Level Won: Rewarded Ad shown on every win (+25 bonus coins on completion).
 * 3. Level Lost: Interstitial Ad shown on level loss.
 */
class AdPacingPolicy(
    private val minInterstitialIntervalMs: Long = 60_000L,
    private val rewardedGoodwillCooldownMs: Long = 60_000L,
    private val winsBetweenInterstitials: Int = 2
) {
    var totalWinsInSession: Int = 0
        private set
    var totalLossesInSession: Int = 0
        private set
    var winsSinceLastInterstitial: Int = 0
        private set
    var lastInterstitialShownAtMs: Long = 0L
        private set
    var lastRewardedWatchedAtMs: Long = 0L
        private set

    fun recordLevelWin() {
        totalWinsInSession++
        winsSinceLastInterstitial++
    }

    fun recordLevelLost() {
        totalLossesInSession++
    }

    fun shouldShowRewardedOnWin(): Boolean = true

    fun shouldShowInterstitialOnLose(): Boolean = true

    fun recordRewardedAdWatched(nowMs: Long) {
        lastRewardedWatchedAtMs = nowMs
        winsSinceLastInterstitial = 0
    }

    fun shouldShowInterstitialOnWin(nowMs: Long): Boolean {
        if (totalWinsInSession < 2) return false
        if (winsSinceLastInterstitial < winsBetweenInterstitials) return false
        if (lastRewardedWatchedAtMs > 0L && (nowMs - lastRewardedWatchedAtMs) < rewardedGoodwillCooldownMs) {
            return false
        }
        if (lastInterstitialShownAtMs > 0L && (nowMs - lastInterstitialShownAtMs) < minInterstitialIntervalMs) {
            return false
        }
        return true
    }

    fun recordInterstitialShown(nowMs: Long) {
        lastInterstitialShownAtMs = nowMs
        winsSinceLastInterstitial = 0
    }
}
