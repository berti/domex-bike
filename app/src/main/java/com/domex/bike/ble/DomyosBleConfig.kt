package com.domex.bike.ble

object DomyosBleConfig {
    const val SCAN_STOP_SETTLE_MS = 200L
    const val POST_CONNECT_SETTLE_MS = 300L
    const val POST_CCCD_SETTLE_MS = 350L
    const val WRITE_TIMEOUT_MS = 800L
    const val RESPONSE_TIMEOUT_MS = 1_000L
    const val STEP_RETRY_BACKOFF_MS = 250L
    const val MAX_STEP_RETRIES = 3
    const val INITIAL_CONNECT_MAX_ATTEMPTS = 3
    const val INITIAL_CONNECT_BACKOFF_MS = 600L
    const val MID_RIDE_RECONNECT_MAX_ATTEMPTS = 5
    const val MID_RIDE_RECONNECT_DELAY_MS = 4_000L
    const val POLL_INTERVAL_MS = 300L
    const val DEBUG_LOG_LIMIT = 100
}
