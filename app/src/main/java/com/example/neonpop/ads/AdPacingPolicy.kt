package com.example.neonpop.ads

/**
 * Pure, testable ad frequency & anti-irritation pacing policy.
 *
 * Balances strong monetization (banner + opt-in rewarded + paced interstitial)
 * with player comfort:
 * 1. First-win grace period: never interrupts a player's very first win.
 * 2. Frequency cap: shows an interstitial at most once every 2 wins.
 * 3. Time cooldown: enforces at least 60 seconds between interstitials.
 * 4. Rewarded goodwill cooldown: if the player just watched a rewarded ad,
 *    skips any interstitial for 60 seconds so they never see back-to-back ads.
 */
class AdPacingPolicy(
    private val minInterstitialIntervalMs: Long = 60_000L,
    private val rewardedGoodwillCooldownMs: Long = 60_000L,
    private val winsBetweenInterstitials: Int = 2
) {
    var totalWinsInSession: Int = 0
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

    fun recordRewardedAdWatched(nowMs: Long) {
        lastRewardedWatchedAtMs = nowMs
        // Reset win counter too so player isn't hit with an interstitial right after watching a rewarded ad
        winsSinceLastInterstitial = 0
    }

    fun shouldShowInterstitialOnWin(nowMs: Long): Boolean {
        // 1. First-win grace period for smooth onboarding
        if (totalWinsInSession < 2) return false

        // 2. Require at least N wins since the previous interstitial
        if (winsSinceLastInterstitial < winsBetweenInterstitials) return false

        // 3. Respect rewarded-ad goodwill cooldown
        if (lastRewardedWatchedAtMs > 0L && (nowMs - lastRewardedWatchedAtMs) < rewardedGoodwillCooldownMs) {
            return false
        }

        // 4. Enforce minimum time between interstitials (once one has been shown)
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
