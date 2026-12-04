package com.rout.watch.idlix

import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class IdlixPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(IdlixProvider())

        // Tombol gear di beranda membuka pilihan subtitle, coba ulang, dan rekomendasi.
        openSettings = { ctx ->
            (ctx as? FragmentActivity)?.supportFragmentManager?.let { manager ->
                IdlixSettingsFragment().show(manager, "IdlixSettings")
            }
        }
    }
}
