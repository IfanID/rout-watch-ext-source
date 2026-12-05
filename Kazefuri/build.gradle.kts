dependencies {
    // Dipakai oleh pengaturan plugin (BottomSheetDialogFragment), disediakan app.
    implementation("com.google.android.material:material:1.12.0")
}

version = 5

cloudstream {
    description = "Streaming donghua subtitle Indonesia dari Kazefuri"
    authors = listOf("IfanID")

    /**
     * Status int:
     * 0: Down, 1: Ok, 2: Slow, 3: Beta-only
     **/
    status = 1

    tvTypes = listOf("Anime", "AnimeMovie")
    language = "id"

    // Plugin ini tidak memuat resource Android sendiri, jadi tidak perlu aapt2.
    requiresResources = false

    iconUrl = "https://amp.kazefuri.cloud/assets/favicon.webp"
}
