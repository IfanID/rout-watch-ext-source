dependencies {
    // Dipakai oleh pengaturan plugin (BottomSheetDialogFragment), disediakan app.
    implementation("com.google.android.material:material:1.12.0")
}

version = 4

cloudstream {
    description = "Film dan series subtitle Indonesia dari Idlix"
    authors = listOf("IfanID")

    /**
     * Status int:
     * 0: Down, 1: Ok, 2: Slow, 3: Beta-only
     **/
    status = 1

    tvTypes = listOf("Movie", "TvSeries")
    language = "id"

    // Plugin ini tidak memuat resource Android sendiri, jadi tidak perlu aapt2.
    requiresResources = false

    iconUrl = "https://idlixmovie.com/uploads/branding/mso388wh-4a1d10183f.png"
}
