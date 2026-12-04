package com.rout.watch.kazefuri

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
class KazefuriSettingsFragment : BottomSheetDialogFragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }

        val onSurface = ctx.themeColor(android.R.attr.textColorPrimary, DEFAULT_ON_SURFACE)
        val onSurfaceVariant =
            ctx.themeColor(android.R.attr.textColorSecondary, DEFAULT_ON_SURFACE_VARIANT)
        val surfaceVariant = ctx.themeColor(
            com.google.android.material.R.attr.colorSurfaceVariant,
            DEFAULT_SURFACE_VARIANT
        )
        val outlineVariant = ctx.themeColor(
            com.google.android.material.R.attr.colorOutlineVariant,
            DEFAULT_OUTLINE_VARIANT
        )
        val accent = ctx.themeColor(android.R.attr.colorAccent, DEFAULT_ACCENT)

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
                setColor(outlineVariant)
            }
        })

        root.addView(textLabel(ctx, "Pengaturan Rout Watch", 20f, onSurface, bold = true))
        root.addView(textLabel(ctx, "Atur daftar yang tampil di beranda.", 14f, onSurfaceVariant).apply {
            layoutParams = fullWidthParams().apply { topMargin = dp(4) }
        })

        root.addView(textLabel(ctx, "RENTANG POPULER", 12f, accent, bold = true).apply {
            letterSpacing = 0.1f
            layoutParams = fullWidthParams().apply {
                topMargin = dp(24)
                bottomMargin = dp(10)
            }
        })

        // RadioGroup sekaligus jadi kartu tempat pilihan berkumpul.
        val group = RadioGroup(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(surfaceVariant)
            }
            layoutParams = fullWidthParams()
            setPadding(0, dp(6), 0, dp(6))
        }

        KazefuriProvider.POPULAR_RANGES.forEachIndexed { index, range ->
            if (index > 0) group.addView(divider(ctx, dp(56), outlineVariant))
            group.addView(optionRow(ctx, dp, index, range, onSurface, onSurfaceVariant))
        }

        group.setOnCheckedChangeListener { _, checkedId ->
            val index = checkedId - ID_BASE
            if (index in KazefuriProvider.POPULAR_RANGES.indices) {
                KazefuriProvider.popularRange = KazefuriProvider.POPULAR_RANGES[index]
            }
        }
        root.addView(group)

        return root
    }

    override fun onStart() {
        super.onStart()
        // Buka panel penuh agar semua pilihan langsung terlihat.
        (dialog as? BottomSheetDialog)?.behavior?.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun optionRow(
        ctx: Context,
        dp: (Int) -> Int,
        index: Int,
        range: String,
        titleColor: Int,
        descriptionColor: Int
    ): LinearLayout {
        val label = KazefuriProvider.POPULAR_LABELS[index]
        val description = rangeDescription(range)

        val radio = MaterialRadioButton(ctx).apply {
            id = ID_BASE + index
            text = label
            textSize = 16f
            setTextColor(titleColor)
            isChecked = range == KazefuriProvider.popularRange
            // TalkBack membaca label beserta keterangannya sekaligus.
            contentDescription = "$label. $description"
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
            addView(textLabel(ctx, description, 13f, descriptionColor).apply {
                setPadding(dp(36), 0, 0, 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            setOnClickListener { radio.isChecked = true }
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

    private fun rangeDescription(range: String): String = when (range) {
        "weekly" -> "7 hari terakhir"
        "monthly" -> "30 hari terakhir"
        else -> "Sejak awal"
    }

    private companion object {
        const val ID_BASE = 100
        const val DEFAULT_ON_SURFACE = 0xFFECECEC.toInt()
        const val DEFAULT_ON_SURFACE_VARIANT = 0xFFAAAAAA.toInt()
        const val DEFAULT_SURFACE_VARIANT = 0xFF2B2B33.toInt()
        const val DEFAULT_OUTLINE_VARIANT = 0x33FFFFFF
        const val DEFAULT_ACCENT = 0xFF5C6BC0.toInt()
    }
}
