package com.raulhrn.vox

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.raulhrn.vox.data.CifraStore
import com.raulhrn.vox.data.IncomingImport
import com.raulhrn.vox.data.Prefs
import com.raulhrn.vox.data.SongStore
import com.raulhrn.vox.ui.VoxApp
import com.raulhrn.vox.ui.VoxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(applicationContext)
        SongStore.init(applicationContext)
        CifraStore.init(applicationContext)
        if (savedInstanceState == null) IncomingImport.handle(applicationContext, intent)
        enableEdgeToEdge()
        setContent {
            VoxTheme { VoxApp() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        IncomingImport.handle(applicationContext, intent)
    }
}
