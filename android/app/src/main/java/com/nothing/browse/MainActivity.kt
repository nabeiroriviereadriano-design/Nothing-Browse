package com.nothing.browse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as NothingBrowseApp
        val s = GeckoSession()
        s.open(app.runtime)
        s.loadUri("https://example.org")
        setContent {
            Text("probe")
            AndroidView(factory = { GeckoView(it).apply { setSession(s) } })
        }
    }
}
