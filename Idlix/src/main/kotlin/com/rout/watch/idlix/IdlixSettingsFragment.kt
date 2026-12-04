package com.rout.watch.idlix

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/**
 * Panel login akun Idlix yang naik dari bawah beranda.
 *
 * Akun dipakai agar resolusi naik sampai 1080p; tanpa login server membatasi
 * pada 720p. Warna diambil dari tema aplikasi supaya tetap terbaca di mode
 * terang maupun gelap, dan seluruh tampilan dibangun dari kode agar plugin
 * tidak perlu memuat resource Android.
 */
class IdlixSettingsFragment : BottomSheetDialogFragment() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var identifierInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var authButton: MaterialButton
    private lateinit var authStatus: TextView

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

        root.addView(textLabel(ctx, "Akun Idlix", 20f, colors.onSurface, bold = true))
        root.addView(
            textLabel(ctx, "Masuk untuk membuka resolusi sampai 1080p.", 14f, colors.onSurfaceVariant)
                .apply { layoutParams = fullWidthParams().apply { topMargin = dp(4) } }
        )

        identifierInput = inputField(ctx, dp, "Email atau username", colors, password = false).apply {
            setText(IdlixProvider.authIdentifier)
        }
        passwordInput = inputField(ctx, dp, "Kata sandi", colors, password = true)
        root.addView(identifierInput)
        root.addView(passwordInput)

        authStatus = textLabel(ctx, "", 13f, colors.onSurfaceVariant).apply {
            layoutParams = fullWidthParams().apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }
        root.addView(authStatus)

        authButton = MaterialButton(ctx).apply {
            layoutParams = fullWidthParams()
            setOnClickListener {
                if (IdlixProvider.isLoggedIn) logout() else login()
            }
        }
        root.addView(authButton)
        renderAuthState()

        return root
    }

    /** Tampilkan status akun pada tombol dan keterangan. */
    private fun renderAuthState() {
        if (IdlixProvider.isLoggedIn) {
            authButton.text = "Keluar"
            authStatus.text =
                "Masuk sebagai ${IdlixProvider.authUsername.ifBlank { IdlixProvider.authIdentifier }}. Resolusi sampai 1080p."
            passwordInput.setText("")
        } else {
            authButton.text = "Masuk"
            authStatus.text = "Belum masuk. Tanpa akun resolusi dibatasi 720p."
        }
    }

    private fun login() {
        val identifier = identifierInput.text.toString().trim()
        val password = passwordInput.text.toString()
        setAuthBusy(true, "Sedang masuk...")

        // Login berjalan di thread latar agar panel tidak membeku; hasilnya dikembalikan ke UI.
        Thread {
            val result = IdlixAccount.login(identifier, password)
            mainHandler.post {
                setAuthBusy(false, null)
                val token = result.token
                if (token == null) {
                    authStatus.text = result.error
                    return@post
                }
                IdlixProvider.authToken = token
                IdlixProvider.authIdentifier = identifier
                IdlixProvider.authUsername = result.username.orEmpty()
                renderAuthState()
            }
        }.start()
    }

    private fun logout() {
        IdlixProvider.authToken = ""
        IdlixProvider.authUsername = ""
        renderAuthState()
    }

    private fun setAuthBusy(busy: Boolean, message: String?) {
        authButton.isEnabled = !busy
        identifierInput.isEnabled = !busy
        passwordInput.isEnabled = !busy
        if (message != null) authStatus.text = message
    }

    override fun onStart() {
        super.onStart()
        // Buka panel penuh agar semua bagian langsung terlihat.
        (dialog as? BottomSheetDialog)?.behavior?.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun inputField(
        ctx: Context,
        dp: (Int) -> Int,
        hint: String,
        colors: Colors,
        password: Boolean,
    ): EditText = EditText(ctx).apply {
        layoutParams = fullWidthParams().apply { bottomMargin = dp(8) }
        this.hint = hint
        textSize = 16f
        setTextColor(colors.onSurface)
        setHintTextColor(colors.onSurfaceVariant)
        inputType = if (password) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(colors.surfaceVariant)
        }
        contentDescription = hint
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
        const val DEFAULT_ON_SURFACE = 0xFFECECEC.toInt()
        const val DEFAULT_ON_SURFACE_VARIANT = 0xFFAAAAAA.toInt()
        const val DEFAULT_SURFACE_VARIANT = 0xFF2B2B33.toInt()
        const val DEFAULT_OUTLINE_VARIANT = 0x33FFFFFF
        const val DEFAULT_ACCENT = 0xFF5C6BC0.toInt()
    }
}
