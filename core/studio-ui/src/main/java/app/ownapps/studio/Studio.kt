package app.ownapps.studio

/** Studio-wide facts: the same in every OwnApps app (BRAND.md). */
object Studio {
    const val NAME = "OwnApps"
    const val TAGLINE = "Apps you own."
    const val BADGE = "Own it · Offline · Private"
    const val SUPPORT_EMAIL = "ownapps.support@gmail.com"

    /** The four promises, word for word as in BRAND.md. */
    val PROMISES = listOf(
        "No servers" to "Everything runs on your phone, including the AI. Works offline after a one-time download.",
        "No account" to "Open it and use it. No sign-up, no e-mail.",
        "Your data stays yours" to "Nothing you record, read or write leaves the phone; export it any time.",
        "No subscription, no ads" to "Free; an optional tip if you like it.",
    )

    /** Every published app, for "More apps by OwnApps". Add a new app here when it goes live on Play. */
    val APPS = listOf(
        StudioApp("Auto Book", "app.ownapps.autobook", "Reads your e-books aloud, offline."),
        StudioApp("SampleGen Yo", "app.ownapps.samplegenyo", "Describe a sound, get a sound effect."),
        StudioApp("I Ching", "app.ownapps.iching", "Cast a hexagram and read the classic text."),
        StudioApp("Brick Builder 3D", "app.ownapps.brickbuilder", "Build with bricks, layer by layer."),
    )

    /** The promises for an app without an AI model or download: the same four, the first one without "AI". */
    val PROMISES_NO_MODEL = listOf("No servers" to "Everything runs on your phone. Works offline.") + PROMISES.drop(1)

    /** Where the privacy policies live: one page per app, in the public repo engdante/ownapps (GitHub Pages). */
    fun privacyUrl(app: String) = "https://engdante.github.io/ownapps/$app/privacy/"

    fun playUrl(packageName: String) = "https://play.google.com/store/apps/details?id=$packageName"
}

data class StudioApp(val name: String, val packageName: String, val line: String)

/** One open-source component or model, for the licences list in About. */
data class Component(val name: String, val use: String, val license: String)
