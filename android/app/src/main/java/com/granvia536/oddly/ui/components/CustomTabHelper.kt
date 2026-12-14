package com.granvia536.oddly.ui.components

import android.content.Context
import android.content.Intent
import com.granvia536.oddly.ArticleBrowserActivity

object CustomTabHelper {
    fun openUrl(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(context, ArticleBrowserActivity::class.java)
                    .putExtra(ArticleBrowserActivity.EXTRA_URL, url)
            )
        }
    }
}
