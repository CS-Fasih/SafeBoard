package io.github.csfasih.safeboard

import android.app.Application
import android.content.Context
import io.github.csfasih.safeboard.data.ClipboardStore
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.data.RecentImages
import io.github.csfasih.safeboard.ime.EngineHost

class SafeBoardApp : Application() {
    val prefs by lazy { Prefs(this) }
    val engine by lazy { EngineHost(this) }
    val images by lazy { RecentImages(this, prefs) }
    val clipboard by lazy { ClipboardStore(this, prefs, images) }

    companion object {
        fun of(context: Context) = context.applicationContext as SafeBoardApp
    }
}
