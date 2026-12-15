package com.example

import com.example.neonpop.data.SkinColourDatabase
import com.example.neonpop.levels.LevelDatabase
import com.example.neonpop.model.BubbleCell
import com.example.neonpop.model.BubbleColor
import com.example.neonpop.model.BubbleType
import com.example.neonpop.physics.HexGridPhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun testLevelDatabase300LevelsAndShotLimits() {
        assertEquals(300, LevelDatabase.ALL_LEVELS.size)
        assertEquals(8, LevelDatabase.WORLDS.size)

        for (i in 1..300) {
            val level = LevelDatabase.getLevel(i)
            assertEquals(i, level.levelNumber)
            assertTrue(level.gridLayout.isNotEmpty())

            if (i <= 15) {
                assertEquals("Level $i should have 10 shots", 10, level.maxShots)
            } else if (i <= 25) {
                assertEquals("Level $i should have 20 shots", 20, level.maxShots)
            } else {
                assertEquals("Level $i should have 30 shots", 30, level.maxShots)
            }
        }
    }

    @Test
    fun testSkinColourDatabaseColoursAndPricing() {
        assertEquals(1000, SkinColourDatabase.ALL_SKIN_COLOURS.size)
        val defaultColour = SkinColourDatabase.getSkinColour(0)
        assertEquals("Classic Bub Emerald", defaultColour.name)
        assertEquals(60000, defaultColour.price)

        // First 500 colours (id 0..499) are 60,000 coins
        val colour499 = SkinColourDatabase.getSkinColour(499)
        assertEquals(499, colour499.id)
        assertEquals(60000, colour499.price)

        // Colours after 500 (id 500..999) are 120,000 coins
        val colour500 = SkinColourDatabase.getSkinColour(500)
        assertEquals(500, colour500.id)
        assertEquals(120000, colour500.price)

        val colour999 = SkinColourDatabase.getSkinColour(999)
        assertEquals(999, colour999.id)
        assertEquals(120000, colour999.price)
    }

    @Test
    fun testHexGridGeometryAndNeighbors() {
        val physics = HexGridPhysics(maxRows = 16, evenCols = 8, oddCols = 7)
        assertEquals(8, physics.getColsForRow(0))
        assertEquals(7, physics.getColsForRow(1))

        // Check even row neighbors
        val evenNeighbors = physics.getNeighbors(2, 2)
        assertEquals(6, evenNeighbors.size)

        // Check odd row neighbors
        val oddNeighbors = physics.getNeighbors(1, 2)
        assertEquals(6, oddNeighbors.size)

        // Top ceiling row neighbors
        val topNeighbors = physics.getNeighbors(0, 0)
        assertEquals(2, topNeighbors.size)
    }

    @Test
    fun testMatch3FloodFill() {
        val physics = HexGridPhysics(maxRows = 10, evenCols = 8, oddCols = 7)
        val grid: Array<Array<BubbleCell?>> = Array(10) { arrayOfNulls(8) }

        val redType = BubbleType.Normal(BubbleColor.NEON_RED)
        grid[0][0] = BubbleCell(0, 0, redType)
        grid[0][1] = BubbleCell(0, 1, redType)
        grid[1][0] = BubbleCell(1, 0, redType)

        val matches = physics.findMatches(0, 0, grid)
        assertEquals(3, matches.size)
    }

    @Test
    fun testFloatingClusterDetection() {
        val physics = HexGridPhysics(maxRows = 10, evenCols = 8, oddCols = 7)
        val grid: Array<Array<BubbleCell?>> = Array(10) { arrayOfNulls(8) }

        val blue = BubbleType.Normal(BubbleColor.ELECTRIC_BLUE)
        // Row 0 anchor
        grid[0][0] = BubbleCell(0, 0, blue)

        // Isolated bubble in row 3
        grid[3][3] = BubbleCell(3, 3, blue)

        val floating = physics.findFloatingClusters(grid)
        assertEquals(1, floating.size)
        assertTrue(floating.contains(Pair(3, 3)))
    }

    @Test
    fun testDistinctBubbleColorsIncludesBlack() {
        val colors = BubbleColor.entries
        assertEquals(7, colors.size)
        assertTrue(colors.contains(BubbleColor.ONYX_BLACK))
        assertEquals(colors.size, colors.map { it.primaryColor }.toSet().size)
        for (lvl in 1..300) {
            val palette = LevelDatabase.getLevel(lvl).allowedColors
            assertEquals("Level $lvl palette should have unique colors", palette.size, palette.toSet().size)
        }
    }

    @Test
    fun testAdPacingPolicyBalancesRevenueAndNonIrritation() {
        val policy = com.example.neonpop.ads.AdPacingPolicy(
            minInterstitialIntervalMs = 60_000L,
            rewardedGoodwillCooldownMs = 60_000L,
            winsBetweenInterstitials = 2
        )

        // Win 1: First-win grace period -> no interstitial
        policy.recordLevelWin()
        assertEquals(false, policy.shouldShowInterstitialOnWin(10_000L))

        // Win 2: Natural break after 2 wins -> show interstitial
        policy.recordLevelWin()
        assertEquals(true, policy.shouldShowInterstitialOnWin(30_000L))
        policy.recordInterstitialShown(30_000L)

        // Win 3 (immediately after): no interstitial
        policy.recordLevelWin()
        assertEquals(false, policy.shouldShowInterstitialOnWin(45_000L))

        // Win 4 within 60s cooldown: still blocked so user isn't irritated
        policy.recordLevelWin()
        assertEquals(false, policy.shouldShowInterstitialOnWin(70_000L))

        // Once 60s has elapsed since previous interstitial: ready to show
        assertEquals(true, policy.shouldShowInterstitialOnWin(95_000L))
        policy.recordInterstitialShown(95_000L)

        // Watching a rewarded ad grants a 60s goodwill cooldown (no back-to-back interstitial)
        policy.recordRewardedAdWatched(100_000L)
        policy.recordLevelWin()
        policy.recordLevelWin()
        assertEquals(false, policy.shouldShowInterstitialOnWin(130_000L))
        assertEquals(true, policy.shouldShowInterstitialOnWin(165_000L))

        // Swapped Win/Lose ad policy: Rewarded on every win, Interstitial on level loss
        assertEquals(true, policy.shouldShowRewardedOnWin())
        policy.recordLevelLost()
        assertEquals(1, policy.totalLossesInSession)
        assertEquals(true, policy.shouldShowInterstitialOnLose())
    }
}
