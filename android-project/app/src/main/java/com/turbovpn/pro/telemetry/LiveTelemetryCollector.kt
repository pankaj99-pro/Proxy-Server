package com.turbovpn.pro.telemetry

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.SystemClock
import com.turbovpn.pro.data.model.SpeedSample
import com.turbovpn.pro.data.model.TunnelMetrics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Samples live kernel TrafficStats rx/tx byte counters every 1000ms
 * and tracks physical/VPN transport capabilities via ConnectivityManager.
 */
@Singleton
class LiveTelemetryCollector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val _metrics = MutableStateFlow(TunnelMetrics())
    val metrics: StateFlow<TunnelMetrics> = _metrics.asStateFlow()

    private val _isNetworkOnline = MutableStateFlow(true)
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()

    private var samplingJob: Job? = null
    private var baselineRxBytes: Long = 0L
    private var baselineTxBytes: Long = 0L

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    init {
        registerConnectivityObserver()
    }

    fun startSampling(scope: CoroutineScope) {
        if (samplingJob?.isActive == true) return

        val initialRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val initialTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        baselineRxBytes = initialRx
        baselineTxBytes = initialTx

        samplingJob = scope.launch(Dispatchers.Default) {
            var prevRx = initialRx
            var prevTx = initialTx
            var prevTimeMs = SystemClock.elapsedRealtime()
            val historyBuffer = ArrayDeque<SpeedSample>(32)

            while (isActive) {
                delay(1000L)
                val nowMs = SystemClock.elapsedRealtime()
                val curRx = TrafficStats.getTotalRxBytes()
                val curTx = TrafficStats.getTotalTxBytes()

                if (curRx == TrafficStats.UNSUPPORTED.toLong() || curTx == TrafficStats.UNSUPPORTED.toLong()) {
                    continue
                }

                val dtSec = ((nowMs - prevTimeMs).coerceAtLeast(1L)) / 1000.0
                val dlBps = ((curRx - prevRx).coerceAtLeast(0L)) / dtSec
                val ulBps = ((curTx - prevTx).coerceAtLeast(0L)) / dtSec
                val sessionBytes = ((curRx - baselineRxBytes) + (curTx - baselineTxBytes)).coerceAtLeast(0L)

                if (historyBuffer.size >= 24) {
                    historyBuffer.removeFirst()
                }
                historyBuffer.addLast(
                    SpeedSample(
                        timestampMs = nowMs,
                        downloadBytesPerSec = dlBps,
                        uploadBytesPerSec = ulBps
                    )
                )

                _metrics.value = TunnelMetrics(
                    downloadBytesPerSec = dlBps,
                    uploadBytesPerSec = ulBps,
                    sessionTotalBytes = sessionBytes,
                    history = historyBuffer.toList()
                )

                prevRx = curRx
                prevTx = curTx
                prevTimeMs = nowMs
            }
        }
    }

    fun stopSampling() {
        samplingJob?.cancel()
        samplingJob = null
        _metrics.value = TunnelMetrics()
    }

    private fun registerConnectivityObserver() {
        val active = connectivityManager.activeNetwork
        val caps = connectivityManager.getNetworkCapabilities(active)
        _isNetworkOnline.value = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        connectivityManager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _isNetworkOnline.value = true
            }

            override fun onLost(network: Network) {
                _isNetworkOnline.value = false
            }
        })
    }
}
