package io.github.gmepar.curlyplay.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, zero-dependency mDNS advertiser for permanent LAN discovery at
 * http://curlyplay.local:8787.
 *
 * 1) Registers `_http._tcp.` service "CurlyPlay" via Android NsdManager.
 * 2) Runs a tiny defensive UDP multicast responder on 224.0.0.251:5353 answering
 *    DNS A-record queries for `curlyplay.local` with the TV's current local IPv4
 *    address (TTL 60s), acquiring WifiManager.MulticastLock ONLY while running.
 *
 * All socket, multicast, and NSD calls are defensively wrapped in try/catch(Throwable)
 * so restricted AOSP 9 TV firmwares never crash and fall back smoothly to numeric IP.
 */
class MdnsAdvertiser(
    context: Context,
    private val port: Int = WebRemoteServer.DEFAULT_PORT
) {

    private val appContext: Context = context.applicationContext
    private val running = AtomicBoolean(false)

    @Volatile
    private var nsdManager: NsdManager? = null
    @Volatile
    private var registrationListener: NsdManager.RegistrationListener? = null
    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile
    private var multicastSocket: MulticastSocket? = null
    private var responderThread: Thread? = null

    fun isActive(): Boolean = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        registerNsdService()
        startMulticastResponder()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        unregisterNsdService()
        stopMulticastResponder()
    }

    private fun registerNsdService() {
        try {
            val mgr = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            val info = NsdServiceInfo().apply {
                serviceName = SERVICE_NAME
                serviceType = SERVICE_TYPE
                port = this@MdnsAdvertiser.port
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) = Unit
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) = Unit
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
            }
            nsdManager = mgr
            registrationListener = listener
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Throwable) {
            registrationListener = null
        }
    }

    private fun unregisterNsdService() {
        val mgr = nsdManager
        val listener = registrationListener
        registrationListener = null
        if (mgr != null && listener != null) {
            try {
                mgr.unregisterService(listener)
            } catch (_: Throwable) {
                // Safe teardown
            }
        }
    }

    private fun startMulticastResponder() {
        responderThread = Thread({
            var lock: WifiManager.MulticastLock? = null
            var socket: MulticastSocket? = null
            var groupAddr: InetAddress? = null
            val joinedIfaces = ArrayList<NetworkInterface>(4)
            var joinedDefaultGroup = false
            try {
                // WifiManager may be absent or restricted on Ethernet-only TV boxes; never fail startup
                try {
                    val wifiMgr = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    if (wifiMgr != null) {
                        lock = wifiMgr.createMulticastLock("CurlyPlay-mDNS").apply {
                            setReferenceCounted(false)
                            acquire()
                        }
                        multicastLock = lock
                    }
                } catch (_: Throwable) {
                    lock = null
                }

                val group = InetAddress.getByName(MDNS_GROUP_IP)
                groupAddr = group
                val groupSockAddr = InetSocketAddress(group, MDNS_PORT)
                socket = MulticastSocket(MDNS_PORT).apply {
                    reuseAddress = true
                    timeToLive = 255
                    soTimeout = 2_000
                }

                // Join mDNS multicast on every active IPv4 LAN interface (Ethernet + Wi-Fi)
                val lanIfaces = WebRemoteServer.getActiveLanMulticastInterfaces()
                for (iface in lanIfaces) {
                    try {
                        socket.joinGroup(groupSockAddr, iface)
                        joinedIfaces.add(iface)
                    } catch (_: Throwable) {
                        // Continue trying remaining interfaces
                    }
                }
                if (joinedIfaces.isEmpty()) {
                    @Suppress("DEPRECATION")
                    socket.joinGroup(group)
                    joinedDefaultGroup = true
                }
                multicastSocket = socket

                val recvBuf = ByteArray(1500)
                while (running.get() && !socket.isClosed) {
                    try {
                        val packet = DatagramPacket(recvBuf, recvBuf.size)
                        socket.receive(packet)
                        handleIncomingDnsPacket(socket, group, packet.data, packet.length, packet.address, packet.port)
                    } catch (_: SocketTimeoutException) {
                        // Normal poll tick so stop() wakes cleanly
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            } catch (_: Throwable) {
                // Firmware/router blocked multicast — fail silently and keep numeric IP working
            } finally {
                if (socket != null && groupAddr != null) {
                    val groupSockAddr = InetSocketAddress(groupAddr, MDNS_PORT)
                    for (iface in joinedIfaces) {
                        try {
                            socket.leaveGroup(groupSockAddr, iface)
                        } catch (_: Throwable) {
                            // Ignore
                        }
                    }
                    if (joinedDefaultGroup) {
                        try {
                            @Suppress("DEPRECATION")
                            socket.leaveGroup(groupAddr)
                        } catch (_: Throwable) {
                            // Ignore
                        }
                    }
                }
                try {
                    socket?.close()
                } catch (_: Throwable) {
                    // Ignore
                }
                multicastSocket = null
                try {
                    if (lock?.isHeld == true) {
                        lock.release()
                    }
                } catch (_: Throwable) {
                    // Ignore
                }
                multicastLock = null
            }
        }, "CurlyPlay-mDNS").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopMulticastResponder() {
        try {
            multicastSocket?.close()
        } catch (_: Throwable) {
            // Ignore
        }
        multicastSocket = null
        try {
            multicastLock?.let { l ->
                if (l.isHeld) l.release()
            }
        } catch (_: Throwable) {
            // Ignore
        }
        multicastLock = null
        responderThread = null
    }

    private fun handleIncomingDnsPacket(
        socket: MulticastSocket,
        group: InetAddress,
        data: ByteArray,
        length: Int,
        senderAddress: InetAddress?,
        senderPort: Int
    ) {
        if (length < 12) return
        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return

        val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (qdCount <= 0 || qdCount > 32) return

        var offset = 12
        var matchedQuery = false
        var requestUnicast = false

        for (q in 0 until qdCount) {
            val (name, nextOffset) = readDnsName(data, length, offset) ?: return
            offset = nextOffset
            if (offset + 4 > length) return
            val qType = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
            val qClassRaw = ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
            offset += 4

            val qClass = qClassRaw and 0x7FFF
            val isQuBit = (qClassRaw and 0x8000) != 0
            if (name.equals(LOCAL_HOSTNAME, ignoreCase = true) &&
                (qType == DNS_TYPE_A || qType == DNS_TYPE_ANY) &&
                (qClass == DNS_CLASS_IN || qClass == DNS_TYPE_ANY)
            ) {
                matchedQuery = true
                if (isQuBit) requestUnicast = true
                break
            }
        }

        if (!matchedQuery) return

        val ipStr = WebRemoteServer.getLocalIpAddress() ?: return
        val ipv4Bytes = parseIpv4Bytes(ipStr) ?: return
        val responseBytes = buildARecordResponse(ipv4Bytes)

        try {
            if ((requestUnicast || senderPort != MDNS_PORT) && senderAddress != null && senderPort > 0) {
                val uniPacket = DatagramPacket(responseBytes, responseBytes.size, senderAddress, senderPort)
                socket.send(uniPacket)
            }
            val multiPacket = DatagramPacket(responseBytes, responseBytes.size, group, MDNS_PORT)
            socket.send(multiPacket)
        } catch (_: Throwable) {
            // Ignore transient multicast send failure
        }
    }

    private fun readDnsName(data: ByteArray, length: Int, startOffset: Int): Pair<String, Int>? {
        val labels = ArrayList<String>(4)
        var pos = startOffset
        var endPos = -1
        var jumps = 0

        while (pos < length) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) {
                if (endPos < 0) endPos = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= length) return null
                val ptr = ((len and 0x3F) shl 8) or (data[pos + 1].toInt() and 0xFF)
                if (ptr >= length || jumps >= 8) return null
                if (endPos < 0) endPos = pos + 2
                pos = ptr
                jumps++
            } else {
                if (len > 63 || pos + 1 + len > length) return null
                val label = String(data, pos + 1, len, Charsets.UTF_8)
                labels.add(label)
                pos += 1 + len
            }
        }
        if (endPos < 0) return null
        return labels.joinToString(".") to endPos
    }

    private fun parseIpv4Bytes(ip: String): ByteArray? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v.toByte()
        }
        return out
    }

    private fun buildARecordResponse(ipv4Bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(64)
        // Header: ID=0, Flags=0x8400 (Response + Authoritative), QD=0, AN=1, NS=0, AR=0
        out.write(0x00)
        out.write(0x00)
        out.write(0x84)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)

        // Answer QNAME: curlyplay.local.
        for (label in LOCAL_HOSTNAME.lowercase(Locale.ROOT).split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size)
            out.write(b)
        }
        out.write(0x00)

        // TYPE = A (1)
        out.write(0x00)
        out.write(0x01)
        // CLASS = IN (1) | cache-flush (0x8000)
        out.write(0x80)
        out.write(0x01)
        // TTL = 60 seconds
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(RESPONSE_TTL_SECONDS)
        // RDLENGTH = 4
        out.write(0x00)
        out.write(0x04)
        out.write(ipv4Bytes)
        return out.toByteArray()
    }

    companion object {
        const val LOCAL_HOSTNAME = "curlyplay.local"
        private const val SERVICE_NAME = "CurlyPlay"
        private const val SERVICE_TYPE = "_http._tcp."
        private const val MDNS_GROUP_IP = "224.0.0.251"
        private const val MDNS_PORT = 5353
        private const val DNS_TYPE_A = 1
        private const val DNS_TYPE_ANY = 255
        private const val DNS_CLASS_IN = 1
        private const val RESPONSE_TTL_SECONDS = 60
    }
}
