package ai.opencode.core.selfrelay

/**
 * Build-time endpoints for a self-hosted OpenCode relay.
 *
 * Fork-only. Upstream compiles Anomaly's hosts into the binary; this object is the one
 * place a retarget changes (see `scripts/android-retarget.sh` in the selfrelay repo).
 * Every default here keeps stock upstream behaviour, so a missed retarget fails safe.
 */
object SelfRelayConfig {
    /** Origin the app mints notification callbacks from (`POST /v2/register`). */
    const val NOTIFY_URL = "https://opencode-notify-relay.anomalyco.workers.dev"

    /** Host of the `https://<host>/pair#<payload>` page accepted as a pairing link. */
    const val PAIR_HOST = "opencode.ai"
}
