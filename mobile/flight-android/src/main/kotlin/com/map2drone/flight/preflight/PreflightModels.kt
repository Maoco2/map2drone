package com.map2drone.flight.preflight

/** Status of a single preflight check. */
enum class CheckStatus {
    PASS,
    WARNING,
    FAIL,
    NOT_APPLICABLE,
}

/** A single typed preflight check result. */
data class PreflightCheck(
    val id: String,
    val title: String,
    val status: CheckStatus,
    val message: String,
)

/**
 * Domain decision (SDK-agnostic, UI-free). The UI only renders this result.
 * [canStart] follows the operational rule: any FAIL blocks START; WARNINGs and
 * NOT_APPLICABLE do not.
 */
data class PreflightResult(
    val checks: List<PreflightCheck>,
    val canStart: Boolean,
    val warnings: List<String>,
) {
    fun check(id: String): PreflightCheck? = checks.firstOrNull { it.id == id }
}

fun CheckStatus.isBlocking(): Boolean = this == CheckStatus.FAIL