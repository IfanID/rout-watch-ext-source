package com.rout.watch.idlix

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * Pengaturan plugin yang naik dari bawah beranda.
 *
 * Warna diambil dari tema aplikasi supaya tetap terbaca di mode terang maupun gelap,
 * dan seluruh tampilan dibangun dari kode agar plugin tidak perlu memuat resource Android.
 */
class IdlixSettingsFragment : BottomSheetDialogFragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }
        val colors = Colors(
            onSurface = ctx.themeColor(android.R.attr.textColorPrimary, DEFAULT_ON_SURFACE),
            onSurfaceVariant =
                ctx.themeColor(android.R.attr.textColorSecondary, DEFAULT_ON_SURFACE_VARIANT),
            accent = ctx.themeColor(android.R.attr.colorAccent, DEFAULT_ACCENT),
            surfaceVariant = ctx.themeColor(
                com.google.android.material.R.attr.colorSurfaceVariant,
                DEFAULT_SURFACE_VARIANT
            ),
            outlineVariant = ctx.themeColor(
                com.google.android.material.R.attr.colorOutlineVariant,
                DEFAULT_OUTLINE_VARIANT
            ),
        )

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(6), dp(24), dp(28))
        }

        // Gagang kecil di atas sebagai petunjuk panel bisa digeser turun.
        root.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
                bottomMargin = dp(18)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(colors.outlineVariant)
            }
        })

        root.addView(textLabel(ctx, "Pengaturan Idlix", 20f, colors.onSurface, bold = true))
        root.addView(textLabel(ctx, "Atur subtitle dan perilaku pemuatan.", 14f, colors.onSurfaceVariant).apply {
            layoutParams = fullWidthParams().apply { topMargin = dp(4) }
        })

        root.addView(sectionTitle(ctx, dp, "BAHASA SUBTITLE", colors))
        root.addView(
            radioCard(
                ctx = ctx,
                dp = dp,
                idBase = SUBTITLE_ID_BASE,
                options = listOf(
                    "Indonesia saja" to "Hanya tampilkan terjemahan Indonesia.",
                    "Indonesia + English" to "Tambahkan juga terjemahan Inggris."
                ),
                selectedIndex = if (IdlixProvider.subtitleMode == IdlixProvider.SUBTITLE_ID_EN) 1 else 0,
                colors = colors,
            ) { index ->
                IdlixProvider.subtitleMode =
                    if (index == 1) IdlixProvider.SUBTITLE_ID_EN else IdlixProvider.SUBTITLE_ID
            }
        )

        root.addView(sectionTitle(ctx, dp, "COBA ULANG STREAM", colors).apply {
            layoutParams = fullWidthParams().apply {
                topMargin = dp(24)
                bottomMargin = dp(2)
            }
        })
        root.addView(textLabel(ctx, "Jumlah percobaan saat endpoint stream gagal (504/000).", 13f, colors.onSurfaceVariant).apply {
            layoutParams = fullWidthParams().apply { bottomMargin = dp(10) }
        })
        root.addView(
            radioCard(
                ctx = ctx,
                dp = dp,
                idBase = RETRY_ID_BASE,
                options = (IdlixProvider.MIN_RETRY..IdlixProvider.MAX_RETRY).map { "$it kali" to "" },
                selectedIndex = (IdlixProvider.streamRetry - IdlixProvider.MIN_RETRY)
                    .coerceIn(0, IdlixProvider.MAX_RETRY - IdlixProvider.MIN_RETRY),
                colors = colors,
            ) { index ->
                IdlixProvider.streamRetry = IdlixProvider.MIN_RETRY + index
            }
        )

        root.addView(sectionTitle(ctx, dp, "REKOMENDASI", colors))
        root.addView(
            radioCard(
                ctx = ctx,
                dp = dp,
                idBase = RECOMMENDATION_ID_BASE,
                options = listOf(
                    "Tampilkan" to "Tampilkan rekomendasi di halaman detail.",
                    "Sembunyikan" to "Lewati request rekomendasi agar halaman lebih cepat."
                ),
                selectedIndex = if (IdlixProvider.showRecommendations) 0 else 1,
                colors = colors,
            ) { index ->
                IdlixProvider.showRecommendations = index == 0
            }
        )

        return root
    }

    override fun onStart() {
        super.onStart()
        // Buka panel penuh agar semua pilihan langsung terlihat.
        (dialog as? BottomSheetDialog)?.behavior?.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun radioCard(
        ctx: Context,
        dp: (Int) -> Int,
        idBase: Int,
        options: List<Pair<String, String>>,
        selectedIndex: Int,
        colors: Colors,
        onSelect: (Int) -> Unit,
    ): RadioGroup {
        // RadioGroup sekaligus jadi kartu tempat pilihan berkumpul.
        val group = RadioGroup(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(colors.surfaceVariant)
            }
            layoutParams = fullWidthParams()
            setPadding(0, dp(6), 0, dp(6))
        }

        options.forEachIndexed { index, (title, description) ->
            if (index > 0) group.addView(divider(ctx, dp(56), colors.outlineVariant))
            group.addView(optionRow(ctx, dp, idBase, index, title, description, colors, selectedIndex))
        }

        group.setOnCheckedChangeListener { _, checkedId ->
            val index = checkedId - idBase
            if (index in options.indices) onSelect(index)
        }
        return group
    }

    private fun optionRow(
        ctx: Context,
        dp: (Int) -> Int,
        idBase: Int,
        index: Int,
        title: String,
        description: String,
        colors: Colors,
        selectedIndex: Int,
    ): LinearLayout {
        val radio = MaterialRadioButton(ctx).apply {
            id = idBase + index
            text = title
            textSize = 16f
            setTextColor(colors.onSurface)
            isChecked = index == selectedIndex
            // TalkBack membaca label beserta keterangannya sekaligus.
            contentDescription = if (description.isBlank()) title else "$title. $description"
        }

        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val ripple = TypedValue()
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
                setBackgroundResource(ripple.resourceId)
            }
            addView(radio)
            if (description.isNotBlank()) {
                addView(textLabel(ctx, description, 13f, colors.onSurfaceVariant).apply {
                    setPadding(dp(36), 0, 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }
            setOnClickListener { radio.isChecked = true }
        }
    }

    private fun sectionTitle(ctx: Context, dp: (Int) -> Int, text: String, colors: Colors): TextView =
        textLabel(ctx, text, 12f, colors.accent, bold = true).apply {
            letterSpacing = 0.1f
            layoutParams = fullWidthParams().apply {
                topMargin = dp(24)
                bottomMargin = dp(10)
            }
        }

    private fun divider(ctx: Context, startMargin: Int, color: Int): View =
        View(ctx).apply {
            background = GradientDrawable().apply { setColor(color) }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (ctx.resources.displayMetrics.density * 1).toInt()
            ).apply { marginStart = startMargin }
        }

    private fun textLabel(
        ctx: Context,
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun fullWidthParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    /** Ambil warna dari tema; pakai nilai cadangan gelap bila atribut tidak tersedia. */
    private fun Context.themeColor(attr: Int, fallback: Int): Int {
        val typed = TypedValue()
        if (!theme.resolveAttribute(attr, typed, true)) return fallback
        return if (typed.resourceId != 0) getColor(typed.resourceId) else typed.data
    }

    private data class Colors(
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val accent: Int,
        val surfaceVariant: Int,
        val outlineVariant: Int,
    )

    private companion object {
        const val SUBTITLE_ID_BASE = 200
        const val RETRY_ID_BASE = 300
        const val RECOMMENDATION_ID_BASE = 400
        const val DEFAULT_ON_SURFACE = 0xFFECECEC.toInt()
        const val DEFAULT_ON_SURFACE_VARIANT = 0xFFAAAAAA.toInt()
        const val DEFAULT_SURFACE_VARIANT = 0xFF2B2B33.toInt()
        const val DEFAULT_OUTLINE_VARIANT = 0x33FFFFFF
        const val DEFAULT_ACCENT = 0xFF5C6BC0.toInt()
    }
}
