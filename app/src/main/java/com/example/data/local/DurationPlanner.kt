package com.example.data.local

import com.example.data.agnes.AgnesCapabilities

object DurationPlanner {

    val presetsSeconds = listOf(15, 30, 60, 120, 300)

    /**
     * Decomposes any requested target duration into a valid sequence of Agnes 4-12s scene durations
     * from {4, 5, 6, 8, 10, 12}.
     * Minimizes scene count while achieving the closest exact match (exact for 4,5,6 and all >= 8).
     */
    fun planSceneDurations(targetSeconds: Int): List<Int> {
        val clamped = targetSeconds.coerceIn(4, 3600)
        val valid = AgnesCapabilities.supportedDurations // [4, 5, 6, 8, 10, 12]
        if (clamped in valid) return listOf(clamped)
        if (clamped == 7) return listOf(8) // 7s cannot be partitioned into valid {4,5,6,8,10,12}; 8s is closest valid

        val dp = IntArray(clamped + 1) { Int.MAX_VALUE }
        val choice = IntArray(clamped + 1) { -1 }
        dp[0] = 0

        for (t in 1..clamped) {
            for (d in valid.reversed()) { // prefer longer 12/10/8 clips to minimize scene count & continuity drift
                if (t >= d && dp[t - d] != Int.MAX_VALUE && dp[t - d] + 1 < dp[t]) {
                    dp[t] = dp[t - d] + 1
                    choice[t] = d
                }
            }
        }

        val result = mutableListOf<Int>()
        var rem = clamped
        while (rem > 0 && choice[rem] != -1) {
            val picked = choice[rem]
            result.add(picked)
            rem -= picked
        }
        return if (result.isEmpty()) listOf(10, 5) else result
    }
}
