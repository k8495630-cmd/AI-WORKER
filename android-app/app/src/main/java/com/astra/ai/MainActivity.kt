package com.astra.ai

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.astra.ai.config.AppConfig
import com.astra.ai.ui.AstraMainScreen
import com.astra.ai.ui.theme.AstraAITheme
import com.astra.ai.viewmodel.AstraViewModel
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (AppConfig.firebaseConfigured) {
            try {
                if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this)
                val auth = FirebaseAuth.getInstance()
                if (auth.currentUser == null) {
                    auth.signInAnonymously().addOnFailureListener { e ->
                        Log.w("AstraAI", "Anonymous sign-in failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Log.w("AstraAI", "Firebase init failed: ${e.message}")
            }
        }

        val openTaskId = intent?.getStringExtra("open_task_id")

        setContent {
            AstraAITheme {
                val vm: AstraViewModel = viewModel()
                LaunchedEffect(openTaskId) {
                    if (openTaskId != null && AppConfig.backendConfigured) vm.startTaskPolling(openTaskId)
                }
                AstraMainScreen(viewModel = vm)
            }
        }
    }
}
