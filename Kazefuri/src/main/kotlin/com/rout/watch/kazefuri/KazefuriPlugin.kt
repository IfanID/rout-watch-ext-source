package com.rout.watch.kazefuri

import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class KazefuriPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(KazefuriProvider())
        registerExtractorAPI(Mecdn())

        // Tombol gear di beranda membuka pilihan rentang daftar "Populer".
        openSettings = { ctx ->
            (ctx as? FragmentActivity)?.supportFragmentManager?.let { manager ->
                KazefuriSettingsFragment().show(manager, "KazefuriSettings")
            }
        }
    }
}
