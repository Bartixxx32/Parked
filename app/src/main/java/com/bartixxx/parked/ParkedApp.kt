package com.bartixxx.parked

import android.app.Application
import com.bartixxx.parked.monitor.MonitorWatchdogWorker
import com.bartixxx.parked.widget.ParkedWidgetUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

class ParkedApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        runCatching { MonitorWatchdogWorker.schedule(this) }
        container.diagnosticsRepository.info("App", "App started")
        observeLatestSpotForWidget()
    }

    /** Keeps the home screen widget in sync with every save, delete and restore. */
    private fun observeLatestSpotForWidget() {
        container.applicationScope.launch {
            container.parkingRepository.latest
                .distinctUntilChanged()
                // Redraw inside the flow so a failed read or redraw is retried as well:
                // resubscribing makes Room emit the current spot again.
                .onEach { ParkedWidgetUpdater.refresh(this@ParkedApp, rethrow = true) }
                .retryWhen { e, attempt ->
                    container.diagnosticsRepository
                        .error("Widget", "Widget observer failed: ${e.javaClass.simpleName}: ${e.message}")
                    delay(WIDGET_RETRY_DELAY_MS * (attempt + 1).coerceAtMost(10))
                    true
                }
                .collect()
        }
    }

    private companion object {
        const val WIDGET_RETRY_DELAY_MS = 30_000L
    }
}
