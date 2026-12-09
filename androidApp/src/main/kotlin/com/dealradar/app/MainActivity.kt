package com.dealradar.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.dealradar.platform.AndroidHost
import com.dealradar.ui.DealRadarApp
import kotlinx.coroutines.CompletableDeferred

class MainActivity : ComponentActivity() {
    private var pending: CompletableDeferred<Boolean>? = null

    // Must be registered before the Activity is STARTED, hence a property initialiser.
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        pending?.complete(result.values.any { it })
        pending = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AndroidHost.permissionRequester = { wanted ->
            val answer = CompletableDeferred<Boolean>()
            pending = answer
            permissions.launch(wanted)
            answer.await()
        }
        val koin = (application as DealRadarApplication).koin
        setContent { DealRadarApp(koin) }
    }

    override fun onDestroy() {
        AndroidHost.permissionRequester = null
        super.onDestroy()
    }
}
