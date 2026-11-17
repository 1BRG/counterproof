package dev.counterproof.app.root

/**
 * Per-app configuration — behavioral toggles and contact/legal info, baked into the binary.
 *
 * This is distinct from:
 * - `Constants` — framework details unlikely to change (DB/prefs file names).
 * - `FeatureFlagManager` — runtime flags controllable remotely via Firebase Remote Config.
 */
object AppConfiguration {

    // TODO(publish): your live privacy policy URL.
    const val URL_PRIVACY_POLICY = ""

    // TODO(publish): your real support email.
    const val CONTACT_EMAIL = "support@example.com"

    /**
     * Counterproof has no premium features: no paywall, no auth, no ads. Keep this `false`.
     */
    const val PREMIUM_FEATURES_ENABLED = false
}
