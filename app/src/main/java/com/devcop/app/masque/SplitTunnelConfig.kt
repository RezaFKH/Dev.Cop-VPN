package com.devcop.app.masque

sealed interface TunAppFilterPlan {
    data class DisallowApps(val packages: Set<String>) : TunAppFilterPlan
    data class AllowApps(val packages: Set<String>) : TunAppFilterPlan
}

object SplitTunnelConfig {
    const val MODE_BYPASS = "bypass"
    const val MODE_ONLY = "only"

    fun normalizeMode(raw: String?): String =
        if (raw == MODE_ONLY) MODE_ONLY else MODE_BYPASS

    fun resolvePlan(
        enabled: Boolean,
        mode: String?,
        selectedPackages: Set<String>,
        selfPackageName: String
    ): TunAppFilterPlan {
        val cleaned = selectedPackages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != selfPackageName }
            .toSet()

        if (!enabled || cleaned.isEmpty()) {
            return TunAppFilterPlan.DisallowApps(setOf(selfPackageName))
        }

        return if (normalizeMode(mode) == MODE_ONLY) {
            TunAppFilterPlan.AllowApps(cleaned)
        } else {
            TunAppFilterPlan.DisallowApps(cleaned + selfPackageName)
        }
    }
}
