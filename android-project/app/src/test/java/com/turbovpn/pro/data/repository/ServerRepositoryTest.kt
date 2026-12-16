package com.turbovpn.pro.data.repository

import android.content.SharedPreferences
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.data.remote.VpnApiService
import com.turbovpn.pro.vpn.NativePacketEngine
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class ServerRepositoryTest {

    private lateinit var primaryServer: MockWebServer
    private lateinit var fallbackServer: MockWebServer
    private lateinit var prefs: InMemorySharedPreferences
    private lateinit var repository: ServerRepository

    @Before
    fun setUp() {
        primaryServer = MockWebServer().apply { start() }
        fallbackServer = MockWebServer().apply { start() }
        prefs = InMemorySharedPreferences()

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()

        val apiService = Retrofit.Builder()
            .baseUrl("https://localhost/")
            .client(okHttp)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(VpnApiService::class.java)

        repository = ServerRepository(
            apiService = apiService,
            packetEngine = NativePacketEngine(),
            prefs = prefs,
            json = json
        ).apply {
            defaultControlPlaneOverride = primaryServer.url("/").toString().trimEnd('/')
            fallbackDiscoveryUrls = listOf(fallbackServer.url("/").toString().trimEnd('/'))
        }
    }

    @After
    fun tearDown() {
        primaryServer.shutdown()
        fallbackServer.shutdown()
    }

    /**
     * Fails the test explicitly if no VPN server is detected.
     */
    private fun requireServersDetected(result: Result<List<VpnServer>>): List<VpnServer> {
        val servers = result.getOrElse { err ->
            fail("No server detected — discovery failed with: ${err.message}")
            return emptyList()
        }
        if (servers.isEmpty()) {
            fail("No server detected — server list returned 0 servers.")
        }
        return servers
    }

    @Test
    fun detectServers_succeedsWhenBackendReturnsValidNodes_andMeasuresLatency() = runTest {
        val probeHost = primaryServer.hostName
        val probePort = primaryServer.port
        val payload = """
            {
              "updatedAt": "2026-12-16T00:00:00Z",
              "servers": [
                {
                  "serverId": "de-fra-01",
                  "countryCode": "DE",
                  "countryName": "Germany",
                  "city": "Frankfurt",
                  "nodeTag": "#DE-01",
                  "endpointIp": "198.51.100.10",
                  "probeHost": "$probeHost",
                  "probePort": $probePort,
                  "port": 51820,
                  "publicKey": "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=",
                  "capacityScore": 14,
                  "latitude": 50.1109,
                  "longitude": 8.6821,
                  "isOperational": true
                }
              ]
            }
        """.trimIndent()

        primaryServer.enqueue(MockResponse().setResponseCode(200).setBody(payload))

        val servers = requireServersDetected(repository.fetchAndProbeServers())

        assertEquals(1, servers.size)
        val detected = servers.first()
        assertEquals("de-fra-01", detected.serverId)
        assertNotNull("Expected TCP probe RTT for detected server", detected.measuredLatencyMs)
        assertTrue(detected.measuredLatencyMs!! > 0)
    }

    @Test(expected = AssertionError::class)
    fun requireServersDetected_failsTestCaseWhenNoServerDetected() = runTest {
        primaryServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"updatedAt":"2026-12-16T00:00:00Z","servers":[]}""")
        )
        fallbackServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"updatedAt":"2026-12-16T00:00:00Z","servers":[]}""")
        )

        val result = repository.fetchAndProbeServers()
        // Must fail via AssertionError because no server was detected
        requireServersDetected(result)
    }

    @Test
    fun fetchAndProbeServers_whenNoServerDetected_returnsDescriptiveFailure() = runTest {
        primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"unavailable"}"""))
        fallbackServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"updatedAt":"2026-12-16T00:00:00Z","servers":[]}""")
        )

        val result = repository.fetchAndProbeServers()

        assertTrue("Expected failure when no servers are detected", result.isFailure)
        val errorMessage = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(
            "Expected clear 'No server detected' diagnostic message, got: $errorMessage",
            errorMessage.contains("No server detected")
        )
    }

    @Test
    fun fetchAndProbeServers_fallsBackToSecondaryEndpointWhenPrimaryFails() = runTest {
        primaryServer.enqueue(MockResponse().setResponseCode(404))
        fallbackServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "updatedAt": "2026-12-16T00:00:00Z",
                      "servers": [
                        {
                          "serverId": "local-vps-01",
                          "countryCode": "US",
                          "countryName": "United States",
                          "city": "Local Bridge",
                          "nodeTag": "#LOCAL-01",
                          "endpointIp": "203.0.113.45",
                          "probeHost": "${fallbackServer.hostName}",
                          "probePort": ${fallbackServer.port},
                          "port": 51820,
                          "publicKey": "Qp9xL3mK8nV2wZ7cR4tY1uI6oP0aS5dF8gH2jK4lM1E=",
                          "isOperational": true
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val servers = requireServersDetected(repository.fetchAndProbeServers())
        assertEquals("local-vps-01", servers.first().serverId)
    }

    @Test
    fun importWireGuardConfig_parsesStandardConfAndDetectsServerOffline() = runTest {
        repository.defaultControlPlaneOverride = ""
        repository.fallbackDiscoveryUrls = emptyList()

        val wgConf = """
            [Interface]
            PrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=
            Address = 10.66.66.7/32
            DNS = 1.1.1.1

            [Peer]
            PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
            AllowedIPs = 0.0.0.0/0, ::/0
            Endpoint = 198.51.100.77:51820
        """.trimIndent()

        val importResult = repository.importWireGuardConfig(wgConf, label = "My VPS")
        assertTrue("Expected WireGuard .conf import to succeed", importResult.isSuccess)

        val servers = requireServersDetected(repository.fetchAndProbeServers())
        assertEquals(1, servers.size)
        assertEquals("My VPS", servers.first().city)
        assertEquals("198.51.100.77", servers.first().endpointIp)
        assertEquals("10.66.66.7/32", servers.first().clientAddress)
        assertTrue(servers.first().isManualNode)
        assertTrue(servers.first().isOperational)
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)

        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int =
            (map[key] as? Int) ?: defValue

        override fun getLong(key: String?, defValue: Long): Long =
            (map[key] as? Long) ?: defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            (map[key] as? Float) ?: defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue

        override fun contains(key: String?): Boolean = map.containsKey(key)

        override fun edit(): SharedPreferences.Editor = EditorImpl()

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = REMOVE_SENTINEL
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v === REMOVE_SENTINEL || v == null) {
                        map.remove(k)
                    } else {
                        map[k] = v
                    }
                }
            }
        }

        private companion object {
            val REMOVE_SENTINEL = Any()
        }
    }
}
