package com.bandnav.bridge

data class Decision(
    val shouldPush: Boolean,
    val reason: String
)

object DebounceEngine {
    private var lastSignature: String? = null
    private var lastBody: String? = null
    private var lastPushTimeMs: Long = 0L
    private var lastBucket: Int = Int.MAX_VALUE

    fun evaluate(nav: ParsedNav, cooldownSec: Int, nowMs: Long = System.currentTimeMillis()): Decision {
        val body = nav.formatBody()
        if (body == lastBody && (nowMs - lastPushTimeMs) < 30_000L) {
            return Decision(false, "内容完全一致，跳过")
        }

        val elapsed = nowMs - lastPushTimeMs
        val currentBucket = distanceBucket(nav.distanceMeters)

        // 1. Maneuver/road changed -> allow rapid push (1.5s guard against flicker)
        if (nav.maneuverSignature != lastSignature) {
            if (elapsed < 1500L) {
                return Decision(false, "防抖窗口(${elapsed}ms)，跳过")
            }
            record(nav.maneuverSignature, body, currentBucket, nowMs)
            return Decision(true, "转向/路段变化，立即推送")
        }

        // 2. Same turn: push when crossing key distance bucket (500m -> 200m -> 100m -> 50m -> 25m)
        if (currentBucket < lastBucket) {
            if (elapsed < 1500L) {
                return Decision(false, "关键节点防抖(${elapsed}ms)")
            }
            record(nav.maneuverSignature, body, currentBucket, nowMs)
            return Decision(true, "进入关键距离区间(${nav.distanceMeters ?: "?"}米)")
        }

        // 3. Otherwise respect user cooldown interval only if distance changed noticeably
        if (elapsed >= cooldownSec * 1000L && currentBucket <= 3) {
            record(nav.maneuverSignature, body, currentBucket, nowMs)
            return Decision(true, "临近路口定时刷新(${cooldownSec}s)")
        }

        return Decision(false, "同路段免打扰过滤")
    }

    fun reset() {
        lastSignature = null
        lastBody = null
        lastPushTimeMs = 0L
        lastBucket = Int.MAX_VALUE
    }

    private fun record(sig: String, body: String, bucket: Int, nowMs: Long) {
        lastSignature = sig
        lastBody = body
        lastBucket = bucket
        lastPushTimeMs = nowMs
    }

    private fun distanceBucket(meters: Int?): Int {
        if (meters == null) return 99
        return when {
            meters <= 25 -> 0
            meters <= 50 -> 1
            meters <= 100 -> 2
            meters <= 200 -> 3
            meters <= 500 -> 4
            meters <= 1000 -> 5
            else -> 6
        }
    }
}
