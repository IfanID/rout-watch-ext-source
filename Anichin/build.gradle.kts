version = 1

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

    iconUrl = "https://anichin.moe/wp-content/uploads/2023/05/cropped-7c6qsksq-1-300x300.png"
}
