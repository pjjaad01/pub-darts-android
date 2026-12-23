package uk.co.pubdartspro.game

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LanMultiplayer(
    private val context: Context,
    private val onEvent: (String) -> Unit
) {
    companion object {
        const val SERVICE_TYPE = "_pubdartspro._tcp."
        const val DEFAULT_PORT = 8989
    }

    private val nsdManager: NsdManager =
        context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager: WifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private val ioExecutor = Executors.newCachedThreadPool()
    private val sendExecutor = Executors.newSingleThreadExecutor()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var writer: PrintWriter? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)
    private val active = AtomicBoolean(false)

    private fun emit(obj: JSONObject) {
        onEvent(obj.toString())
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager.createMulticastLock("pub_darts_pro_nsd").apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    fun getLocalIpv4(): String {
        var fallback = ""
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return ""
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (iface.name.startsWith("wlan") || iface.name.startsWith("ap")) {
                            return ip
                        }
                        if (fallback.isEmpty()) fallback = ip
                    }
                }
            }
        } catch (_: Exception) {
        }
        return fallback
    }

    fun startHost(roomCode: String) {
        stopAll()
        active.set(true)
        acquireMulticastLock()

        ioExecutor.execute {
            try {
                val srv = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(DEFAULT_PORT))
                    }
                } catch (_: Exception) {
                    ServerSocket(0)
                }
                serverSocket = srv
                val port = srv.localPort
                val ip = getLocalIpv4()

                registerNsdService(roomCode, port)

                emit(JSONObject().apply {
                    put("type", "hosting")
                    put("roomCode", roomCode)
                    put("ip", ip)
                    put("port", port)
                })

                val peer = srv.accept()
                if (!active.get()) {
                    try { peer.close() } catch (_: Exception) {}
                    return@execute
                }

                // Stop broadcasting once challenger connects
                unregisterNsdService()
                attachSocket(peer, "p1")
            } catch (e: Exception) {
                if (active.get()) {
                    emit(JSONObject().apply {
                        put("type", "error")
                        put("message", e.message ?: "Could not start Wi-Fi host")
                    })
                }
            }
        }
    }

    private fun registerNsdService(roomCode: String, port: Int) {
        unregisterNsdService()
        val info = NsdServiceInfo().apply {
            serviceName = "PubDarts-$roomCode"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        try {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    private fun unregisterNsdService() {
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            nsdManager.unregisterService(listener)
        } catch (_: Exception) {
        }
    }

    fun startDiscovery() {
        stopDiscovery()
        acquireMulticastLock()
        resolveQueue.clear()
        isResolving.set(false)

        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                emit(JSONObject().apply {
                    put("type", "discoveryError")
                    put("message", "Wi-Fi scan could not start (code $errorCode). You can still connect by IP!")
                })
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(regType: String) {
                emit(JSONObject().apply { put("type", "discoveryStarted") })
            }

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType?.contains("pubdartspro") == true) {
                    resolveQueue.add(service)
                    processNextResolve()
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                emit(JSONObject().apply {
                    put("type", "serviceLost")
                    put("name", service.serviceName)
                })
            }
        }

        discoveryListener = listener
        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            emit(JSONObject().apply {
                put("type", "discoveryError")
                put("message", e.message ?: "Wi-Fi scan error")
            })
        }
    }

    @Suppress("DEPRECATION")
    private fun processNextResolve() {
        if (!isResolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            isResolving.set(false)
            return
        }
        try {
            nsdManager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    isResolving.set(false)
                    processNextResolve()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    val port = serviceInfo.port
                    val name = serviceInfo.serviceName
                    if (!host.isNullOrEmpty() && port > 0) {
                        emit(JSONObject().apply {
                            put("type", "serviceFound")
                            put("name", name)
                            put("host", host)
                            put("port", port)
                        })
                    }
                    isResolving.set(false)
                    processNextResolve()
                }
            })
        } catch (_: Exception) {
            isResolving.set(false)
            processNextResolve()
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        resolveQueue.clear()
        isResolving.set(false)
        try {
            nsdManager.stopServiceDiscovery(listener)
        } catch (_: Exception) {
        }
    }

    fun connectToHost(host: String, port: Int) {
        stopAll()
        active.set(true)
        val cleanHost = host.trim()
        val targetPort = if (port > 0) port else DEFAULT_PORT

        ioExecutor.execute {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(cleanHost, targetPort), 6000)
                if (!active.get()) {
                    try { sock.close() } catch (_: Exception) {}
                    return@execute
                }
                attachSocket(sock, "p2")
            } catch (e: Exception) {
                if (active.get()) {
                    emit(JSONObject().apply {
                        put("type", "error")
                        put("message", "Could not connect to $cleanHost:$targetPort (${e.message ?: "timed out"})")
                    })
                }
            }
        }
    }

    private fun attachSocket(socket: Socket, role: String) {
        clientSocket = socket
        socket.tcpNoDelay = true
        writer = PrintWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), true)

        emit(JSONObject().apply {
            put("type", "connected")
            put("role", role)
        })

        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            while (active.get()) {
                val line = reader.readLine() ?: break
                if (line.isNotBlank()) {
                    emit(JSONObject().apply {
                        put("type", "message")
                        put("payload", line)
                    })
                }
            }
        } catch (_: Exception) {
        } finally {
            if (active.getAndSet(false)) {
                closeSockets()
                emit(JSONObject().apply { put("type", "disconnected") })
            }
        }
    }

    fun sendMessage(jsonLine: String) {
        val clean = jsonLine.replace("\r", "").replace("\n", "")
        sendExecutor.execute {
            try {
                writer?.println(clean)
                writer?.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun closeSockets() {
        try { writer?.close() } catch (_: Exception) {}
        writer = null
        try { clientSocket?.close() } catch (_: Exception) {}
        clientSocket = null
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    fun stopAll() {
        active.set(false)
        unregisterNsdService()
        stopDiscovery()
        closeSockets()
        releaseMulticastLock()
    }

    fun shutdown() {
        stopAll()
        ioExecutor.shutdownNow()
        sendExecutor.shutdownNow()
    }
}
