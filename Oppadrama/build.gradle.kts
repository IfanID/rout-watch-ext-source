version = 6

cloudstream {
    description = "Drama Korea, film, dan variety show subtitle Indonesia dari Oppadrama"
    authors = listOf("IfanID")

    /**
     * Status int:
     * 0: Down, 1: Ok, 2: Slow, 3: Beta-only
     **/
    status = 2

    tvTypes = listOf("Movie", "TvSeries")
    language = "id"

    // Plugin ini tidak memuat resource Android sendiri, jadi tidak perlu aapt2.
    requiresResources = false

    iconUrl = "https://i3.wp.com/212.86.121.175/wp-content/uploads/2021/05/Oppadrama.png"
}
