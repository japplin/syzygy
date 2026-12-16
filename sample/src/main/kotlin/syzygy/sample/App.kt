package syzygy.sample

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class SyzygyApplication : Application() {
    internal lateinit var app: SampleApp
        private set

    override fun onCreate() {
        super.onCreate()
        app = SampleApp()
    }

    override fun onTerminate() {
        app.close()
        super.onTerminate()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = (application as SyzygyApplication).app
        setContent { app.Content() }
    }
}
