package com.getmoddevicehelp.nexusvideo.ui.legal

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import com.getmoddevicehelp.nexusvideo.R
import com.getmoddevicehelp.nexusvideo.databinding.DialogAboutLegalBinding
import com.google.android.material.bottomsheet.BottomSheetDialog

object AboutLegalDialog {

    private enum class LegalDocumentTab { PRIVACY_POLICY, MIT_LICENSE }

    fun show(context: Context): BottomSheetDialog {
        val dialog = BottomSheetDialog(context, R.style.NexusBottomSheetDialog)
        val binding = DialogAboutLegalBinding.inflate(dialog.layoutInflater)
        dialog.setContentView(binding.root)

        binding.webAboutBrand.apply {
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(6, 9, 17))
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "https" && (uri.host == "t.me" || uri.host == "wa.me")) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }
                    return true
                }
            }
            loadUrl("file:///android_asset/about.html")
        }

        fun renderTab(tab: LegalDocumentTab) {
            val isPrivacy = tab == LegalDocumentTab.PRIVACY_POLICY
            binding.tabPrivacyPolicy.setBackgroundResource(
                if (isPrivacy) R.drawable.bg_speed_chip_selected else R.drawable.bg_glass_pill
            )
            binding.tabPrivacyPolicy.setTextColor(ContextCompat.getColor(
                context, if (isPrivacy) R.color.nexus_cyan else R.color.text_secondary
            ))
            binding.tabMitLicense.setBackgroundResource(
                if (!isPrivacy) R.drawable.bg_speed_chip_selected else R.drawable.bg_glass_pill
            )
            binding.tabMitLicense.setTextColor(ContextCompat.getColor(
                context, if (!isPrivacy) R.color.nexus_cyan else R.color.text_secondary
            ))
            binding.tvLegalDocumentBody.setText(
                if (isPrivacy) R.string.legal_privacy_policy_body else R.string.legal_mit_license_body
            )
            binding.scrollLegalDocument.scrollTo(0, 0)
        }

        renderTab(LegalDocumentTab.PRIVACY_POLICY)
        binding.tabPrivacyPolicy.setOnClickListener { renderTab(LegalDocumentTab.PRIVACY_POLICY) }
        binding.tabMitLicense.setOnClickListener { renderTab(LegalDocumentTab.MIT_LICENSE) }
        binding.btnAboutClose.setOnClickListener { dialog.dismiss() }

        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            dialog.window?.apply {
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.82f)
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            }
        }
        dialog.show()
        dialog.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.82f)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        return dialog
    }
}