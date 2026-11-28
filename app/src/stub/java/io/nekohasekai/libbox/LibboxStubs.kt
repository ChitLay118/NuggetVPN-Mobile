package io.nekohasekai.libbox

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * In-memory stub for io.nekohasekai.libbox (sing-box gomobile AAR).
 * The upstream repository builds libbox.aar in CI from Go sources and does not
 * commit the binary AAR to app/libs/. This stub preserves full compilation and
 * service lifecycle behavior in environments without libbox.aar.
 */
object Libbox {
    const val CommandStatus: Int = 0
    const val InterfaceTypeWIFI: Int = 1
    const val InterfaceTypeCellular: Int = 2
    const val InterfaceTypeEthernet: Int = 3
    const val InterfaceTypeOther: Int = 4

    @JvmStatic
    fun setup(options: SetupOptions) {
        // No-op in stub mode
    }

    @JvmStatic
    fun newService(configContent: String, platformInterface: PlatformInterface): BoxService {
        return BoxService(configContent, platformInterface)
    }
}

class SetupOptions {
    var basePath: String = ""
    var workingPath: String = ""
    var tempPath: String = ""
}

class BoxService(
    private val configContent: String,
    private val platformInterface: PlatformInterface
) {
    @Volatile
    var isRunning: Boolean = false
        private set

    fun start() {
        isRunning = true
        platformInterface.writeLog("[stub] libbox.aar is not bundled; running VPN service in local stub mode")
    }

    fun close() {
        if (isRunning) {
            isRunning = false
            platformInterface.writeLog("[stub] sing-box service closed")
        }
    }
}

class CommandServer(
    private val handler: CommandServerHandler,
    private val maxLines: Int
) {
    private var service: BoxService? = null

    fun start() {}

    fun setService(service: BoxService?) {
        this.service = service
    }

    fun writeMessage(message: String) {}

    fun close() {
        service = null
    }
}

interface CommandServerHandler {
    fun serviceReload()
    fun getSystemProxyStatus(): SystemProxyStatus
    fun setSystemProxyEnabled(enabled: Boolean)
    fun postServiceClose()
}

class SystemProxyStatus {
    var available: Boolean = false
    var enabled: Boolean = false
}

class CommandClientOptions {
    var command: Int = 0
    var statusInterval: Long = 500_000_000L
}

class CommandClient(
    private val handler: CommandClientHandler,
    private val options: CommandClientOptions
) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var task: ScheduledFuture<*>? = null

    fun connect() {
        handler.connected()
        val intervalMs = (options.statusInterval / 1_000_000L).coerceAtLeast(250L)
        task = executor.scheduleAtFixedRate({
            try {
                handler.writeStatus(StatusMessage())
            } catch (_: Exception) {
            }
        }, intervalMs, intervalMs, TimeUnit.MILLISECONDS)
    }

    fun disconnect() {
        task?.cancel(true)
        task = null
        executor.shutdownNow()
        handler.disconnected("Disconnected")
    }
}

interface CommandClientHandler {
    fun connected()
    fun disconnected(message: String)
    fun clearLogs()
    fun writeLogs(messages: StringIterator)
    fun writeStatus(message: StatusMessage)
    fun writeGroups(message: OutboundGroupIterator)
    fun initializeClashMode(modeList: StringIterator, currentMode: String)
    fun updateClashMode(newMode: String)
    fun writeConnections(message: Connections)
}

class StatusMessage(
    val uplink: Long = 0L,
    val downlink: Long = 0L,
    val uplinkTotal: Long = 0L,
    val downlinkTotal: Long = 0L
)

interface OutboundGroupIterator
interface Connections

interface StringIterator {
    fun len(): Int
    fun hasNext(): Boolean
    fun next(): String
}

class RoutePrefix(
    private val addr: String,
    private val prefixLen: Int
) {
    fun address(): String = addr
    fun prefix(): Int = prefixLen
}

interface RoutePrefixIterator {
    fun hasNext(): Boolean
    fun next(): RoutePrefix
}

private class EmptyRoutePrefixIterator : RoutePrefixIterator {
    override fun hasNext(): Boolean = false
    override fun next(): RoutePrefix = throw NoSuchElementException()
}

private class EmptyStringIterator : StringIterator {
    override fun len(): Int = 0
    override fun hasNext(): Boolean = false
    override fun next(): String = throw NoSuchElementException()
}

class StringBox(val value: String = "")

class TunOptions {
    var mtu: Int = 9000
    var autoRoute: Boolean = false
    var dnsServerAddress: StringBox = StringBox("1.1.1.1")
    var inet4Address: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet6Address: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet4RouteAddress: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet6RouteAddress: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet4RouteExcludeAddress: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet6RouteExcludeAddress: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet4RouteRange: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var inet6RouteRange: RoutePrefixIterator = EmptyRoutePrefixIterator()
    var includePackage: StringIterator = EmptyStringIterator()
    var excludePackage: StringIterator = EmptyStringIterator()
    var isHTTPProxyEnabled: Boolean = false
    var httpProxyServer: String = ""
    var httpProxyServerPort: Int = 0
}

interface InterfaceUpdateListener {
    fun updateDefaultInterface(
        interfaceName: String,
        interfaceIndex: Int,
        isExpensive: Boolean,
        isConstrained: Boolean
    )
}

interface ExchangeContext {
    fun success(result: String)
    fun errorCode(code: Int)
}

interface LocalDNSTransport {
    fun raw(): Boolean
    fun lookup(ctx: ExchangeContext, network: String, domain: String)
    fun exchange(ctx: ExchangeContext, message: ByteArray)
}

class NetworkInterface {
    var name: String? = null
    var index: Int = 0
    var mtu: Int = 0
    var type: Int = 0
    var dnsServer: StringIterator? = null
    var addresses: StringIterator? = null
    var flags: Int = 0
    var metered: Boolean = false
}

interface NetworkInterfaceIterator {
    fun hasNext(): Boolean
    fun next(): NetworkInterface
}

class WIFIState
class Notification

interface PlatformInterface {
    fun usePlatformAutoDetectInterfaceControl(): Boolean
    fun autoDetectInterfaceControl(fd: Int)
    fun openTun(options: TunOptions): Int
    fun useProcFS(): Boolean
    fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): Int
    fun packageNameByUid(uid: Int): String
    fun uidByPackageName(packageName: String): Int
    fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener)
    fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener)
    fun getInterfaces(): NetworkInterfaceIterator
    fun underNetworkExtension(): Boolean
    fun includeAllNetworks(): Boolean
    fun readWIFIState(): WIFIState?
    fun clearDNSCache()
    fun localDNSTransport(): LocalDNSTransport
    fun sendNotification(notification: Notification)
    fun writeLog(message: String)
    fun systemCertificates(): StringIterator
}
