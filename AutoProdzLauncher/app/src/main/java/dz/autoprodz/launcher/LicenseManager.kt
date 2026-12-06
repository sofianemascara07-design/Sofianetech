package dz.autoprodz.launcher

import android.content.Context

object LicenseManager {
    fun isPro(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = BuildConfig.IS_PRO
}
