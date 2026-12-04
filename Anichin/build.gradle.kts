version = 2

cloudstream {
    description = "Donghua subtitle Indonesia dari Anichin"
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

    // Ikon wp-content menolak request tanpa Referer, jadi dipakai layanan favicon.
    iconUrl = "https://www.google.com/s2/favicons?domain=https://anichin.moe&sz=256"
}
