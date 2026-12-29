package com.bydmax.app.carplay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.view.Surface
import com.bydmax.carplay.ipc.ICarPlayBridgeCallbackV1
import com.bydmax.carplay.ipc.ICarPlayBridgeV1
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Eventos assíncronos recebidos via `ICarPlayBridgeCallbackV1`. */
interface CarPlayBridgeListener {
    fun onConnected(capabilities: CompanionCapabilities?, session: CompanionSessionState?, config: CompanionConfig?)
    fun onDisconnected(died: Boolean, reason: String?)
    fun onSessionStateChanged(state: CompanionSessionState)
    fun onTurnMetadata(turn: CompanionTurnMetadata)
    fun onNowPlayingChanged(media: CompanionNowPlaying)
    fun onHealthWarning(warning: CompanionHealthWarning)
}

/** Abstração de transporte IPC para permitir testes determinísticos em JVM. */
interface CarPlayBridgeTransport {
    fun bind(listener: CarPlayBridgeListener): Boolean
    fun unbind()
    fun isBound(): Boolean
    fun getProtocolVersion(): Int?
    fun getCapabilities(): CompanionCapabilities?
    fun getCurrentSessionState(): CompanionSessionState?
    fun getConfig(): CompanionConfig?
    fun applyConfig(config: CompanionConfig): Boolean
    fun openMainDisplay(): Boolean
    fun openSettings(): Boolean
    fun connect(transportMode: Int): Boolean
    fun disconnect(): Boolean
    fun prepareHandoverToStock(): Boolean
    fun setClusterTarget(target: CompanionClusterTarget): Boolean
    fun releaseClusterTarget(): Boolean
    fun hasPendingReconnectChanges(): Boolean = false
    fun reconnectSession(): Boolean = disconnect() && connect(CarPlayBridgeContract.TRANSPORT_AUTO)
    fun setClusterSurface(surface: Surface?, widthPx: Int, heightPx: Int, dpi: Int): Boolean = false
    fun clearClusterSurface(): Boolean = true
}

/**
 * Cliente IPC do contrato `ICarPlayBridgeV1` para o provedor `CarPlay Atualizado`
 * (`com.bydmax.carplay`).
 *
 * - Registra `IBinder.DeathRecipient` via transporte Android.
 * - Expõe `StateFlow` reativos de conexão, capacidades, sessão, `TURN`, `Now Playing`,
 *   avisos de saúde, config sincronizada e último alvo de cluster (`0.7.8`).
 * - Para provedores `OTHER`, o `CarPlayProviderManager` faz fallback automático para handoff
 *   simples sem tentar bind nesta ponte.
 */
class CarPlayCompanionClient(
    private val transport: CarPlayBridgeTransport,
) : CarPlayBridgeListener {
    private val _connectionState = MutableStateFlow(CompanionConnectionState.UNBOUND)
    val connectionState: StateFlow<CompanionConnectionState> = _connectionState.asStateFlow()

    private val _capabilities = MutableStateFlow<CompanionCapabilities?>(null)
    val capabilities: StateFlow<CompanionCapabilities?> = _capabilities.asStateFlow()

    private val _sessionState = MutableStateFlow(CompanionSessionState())
    val sessionState: StateFlow<CompanionSessionState> = _sessionState.asStateFlow()

    private val _turnMetadata = MutableStateFlow(CompanionTurnMetadata())
    val turnMetadata: StateFlow<CompanionTurnMetadata> = _turnMetadata.asStateFlow()

    private val _nowPlaying = MutableStateFlow(CompanionNowPlaying())
    val nowPlaying: StateFlow<CompanionNowPlaying> = _nowPlaying.asStateFlow()

    private val _healthWarning = MutableStateFlow<CompanionHealthWarning?>(null)
    val healthWarning: StateFlow<CompanionHealthWarning?> = _healthWarning.asStateFlow()

    private val _config = MutableStateFlow(CompanionConfig())
    val config: StateFlow<CompanionConfig> = _config.asStateFlow()

    private val _lastClusterTarget = MutableStateFlow<CompanionClusterTarget?>(null)
    val lastClusterTarget: StateFlow<CompanionClusterTarget?> = _lastClusterTarget.asStateFlow()

    @Volatile
    private var stateObserver: (() -> Unit)? = null

    fun setStateObserver(observer: (() -> Unit)?) {
        stateObserver = observer
    }

    val isConnected: Boolean
        get() = _connectionState.value == CompanionConnectionState.CONNECTED && transport.isBound()

    fun bind(): Boolean {
        if (isConnected) {
            refreshSnapshot()
            return true
        }
        _connectionState.value = CompanionConnectionState.BINDING
        val requested = runCatching { transport.bind(this) }.getOrDefault(false)
        if (!requested) {
            _connectionState.value = CompanionConnectionState.UNAVAILABLE
            return false
        }
        // Transportes síncronos (testes) podem já estar conectados após bind().
        if (transport.isBound() && _connectionState.value != CompanionConnectionState.CONNECTED) {
            onConnected(
                capabilities = runCatching { transport.getCapabilities() }.getOrNull(),
                session = runCatching { transport.getCurrentSessionState() }.getOrNull(),
                config = runCatching { transport.getConfig() }.getOrNull(),
            )
        }
        return true
    }

    fun unbind() {
        runCatching { transport.unbind() }
        _connectionState.value = CompanionConnectionState.UNBOUND
        _sessionState.value = CompanionSessionState(statusDetail = "Desvinculado")
    }

    fun refreshSnapshot() {
        if (!transport.isBound()) return
        runCatching { transport.getCapabilities() }.getOrNull()?.let { _capabilities.value = it }
        runCatching { transport.getCurrentSessionState() }.getOrNull()?.let { _sessionState.value = it }
        runCatching { transport.getConfig() }.getOrNull()?.let { _config.value = it }
    }

    fun getProtocolVersion(): Int? = if (!isConnected) null else runCatching { transport.getProtocolVersion() }.getOrNull()

    fun getConfig(): CompanionConfig? {
        if (!isConnected) return null
        val loaded = runCatching { transport.getConfig() }.getOrNull()
        if (loaded != null) _config.value = loaded
        return loaded
    }

    fun applyConfig(newConfig: CompanionConfig): Boolean {
        if (!isConnected) return false
        val normalized = newConfig.normalized()
        val ok = runCatching { transport.applyConfig(normalized) }.getOrDefault(false)
        if (ok) {
            _config.value = runCatching { transport.getConfig() }.getOrNull() ?: normalized
        }
        return ok
    }

    fun openMainDisplay(): Boolean = isConnected && runCatching { transport.openMainDisplay() }.getOrDefault(false)

    fun openSettings(): Boolean = isConnected && runCatching { transport.openSettings() }.getOrDefault(false)

    fun connect(transportMode: Int = CarPlayBridgeContract.transportCode(_config.value.transportMode)): Boolean {
        if (!isConnected) return false
        val ok = runCatching { transport.connect(transportMode) }.getOrDefault(false)
        if (ok) {
            runCatching { transport.getCurrentSessionState() }.getOrNull()?.let { _sessionState.value = it }
        }
        return ok
    }

    fun disconnect(): Boolean {
        if (!isConnected) return false
        val ok = runCatching { transport.disconnect() }.getOrDefault(false)
        if (ok) {
            runCatching { transport.getCurrentSessionState() }.getOrNull()?.let { _sessionState.value = it }
        }
        return ok
    }

    fun prepareHandoverToStock(): Boolean {
        if (!isConnected) return false
        return runCatching { transport.prepareHandoverToStock() }.getOrDefault(false)
    }

    fun setClusterTarget(target: CompanionClusterTarget): Boolean {
        if (!isConnected) return false
        val ok = runCatching { transport.setClusterTarget(target) }.getOrDefault(false)
        if (ok) {
            _lastClusterTarget.value = target
        }
        return ok
    }

    fun releaseClusterTarget(): Boolean {
        if (!isConnected) return false
        val ok = runCatching { transport.releaseClusterTarget() }.getOrDefault(false)
        if (ok) {
            _lastClusterTarget.value = null
        }
        return ok
    }

    fun hasPendingReconnectChanges(): Boolean {
        if (!isConnected) return false
        return runCatching { transport.hasPendingReconnectChanges() }.getOrDefault(false) ||
            _sessionState.value.pendingReconnectChanges
    }

    fun reconnectSession(): Boolean {
        if (!isConnected) return false
        val ok = runCatching { transport.reconnectSession() }.getOrDefault(false)
        if (ok) {
            runCatching { transport.getCurrentSessionState() }.getOrNull()?.let { _sessionState.value = it }
        }
        return ok
    }

    fun setClusterSurface(surface: Surface?, widthPx: Int, heightPx: Int, dpi: Int): Boolean {
        if (!isConnected) return false
        return runCatching { transport.setClusterSurface(surface, widthPx, heightPx, dpi) }.getOrDefault(false)
    }

    fun clearClusterSurface(): Boolean {
        if (!isConnected) return false
        return runCatching { transport.clearClusterSurface() }.getOrDefault(false)
    }

    fun clearHealthWarning() {
        _healthWarning.value = null
    }

    override fun onConnected(
        capabilities: CompanionCapabilities?,
        session: CompanionSessionState?,
        config: CompanionConfig?,
    ) {
        if (capabilities != null) _capabilities.value = capabilities
        if (session != null) _sessionState.value = session
        if (config != null) _config.value = config
        _connectionState.value = CompanionConnectionState.CONNECTED
        stateObserver?.invoke()
    }

    override fun onDisconnected(died: Boolean, reason: String?) {
        _connectionState.value = if (died) CompanionConnectionState.DEAD else CompanionConnectionState.UNBOUND
        _sessionState.value = CompanionSessionState(
            state = if (died) "ERROR" else "IDLE",
            statusDetail = if (died) "Conexão IPC encerrada" else "Desconectado",
            errorMessage = reason,
        )
        stateObserver?.invoke()
    }

    override fun onSessionStateChanged(state: CompanionSessionState) {
        _sessionState.value = state
        stateObserver?.invoke()
    }

    override fun onTurnMetadata(turn: CompanionTurnMetadata) {
        _turnMetadata.value = turn
        stateObserver?.invoke()
    }

    override fun onNowPlayingChanged(media: CompanionNowPlaying) {
        _nowPlaying.value = media
        stateObserver?.invoke()
    }

    override fun onHealthWarning(warning: CompanionHealthWarning) {
        _healthWarning.value = warning
        stateObserver?.invoke()
    }

    companion object {
        fun createAndroid(context: Context): CarPlayCompanionClient =
            CarPlayCompanionClient(AndroidCarPlayBridgeTransport(context.applicationContext))
    }
}

/** Implementação Android do transporte IPC usando `ICarPlayBridgeV1` + `DeathRecipient`. */
class AndroidCarPlayBridgeTransport(
    context: Context,
) : CarPlayBridgeTransport {
    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile
    private var service: ICarPlayBridgeV1? = null

    @Volatile
    private var rawBinder: IBinder? = null

    @Volatile
    private var bindingRequested: Boolean = false

    @Volatile
    private var listener: CarPlayBridgeListener? = null

    private val callbackStub = object : ICarPlayBridgeCallbackV1.Stub() {
        override fun onSessionStateChanged(state: android.os.Bundle?) {
            val parsed = CompanionSessionState.fromMap(CarPlayBridgeContract.bundleToMap(state))
            listener?.onSessionStateChanged(parsed)
        }

        override fun onTurnMetadata(turn: android.os.Bundle?) {
            val parsed = CompanionTurnMetadata.fromMap(CarPlayBridgeContract.bundleToMap(turn))
            listener?.onTurnMetadata(parsed)
        }

        override fun onNowPlayingChanged(media: android.os.Bundle?) {
            val parsed = CompanionNowPlaying.fromMap(CarPlayBridgeContract.bundleToMap(media))
            listener?.onNowPlayingChanged(parsed)
        }

        override fun onHealthWarning(warning: android.os.Bundle?) {
            CompanionHealthWarning.fromMap(CarPlayBridgeContract.bundleToMap(warning))?.let {
                listener?.onHealthWarning(it)
            }
        }
    }

    private val deathRecipient = IBinder.DeathRecipient {
        val currentListener: CarPlayBridgeListener?
        synchronized(lock) {
            service = null
            rawBinder = null
            currentListener = listener
        }
        currentListener?.onDisconnected(died = true, reason = "O serviço com.bydmax.carplay foi encerrado.")
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null) {
                listener?.onDisconnected(died = true, reason = "Binder nulo retornado pelo serviço.")
                return
            }
            val bridge = ICarPlayBridgeV1.Stub.asInterface(binder)
            val currentListener: CarPlayBridgeListener?
            synchronized(lock) {
                rawBinder = binder
                service = bridge
                currentListener = listener
            }
            runCatching { binder.linkToDeath(deathRecipient, 0) }
            runCatching { bridge.registerCallback(callbackStub) }

            val caps = runCatching { bridge.capabilities }
                .getOrNull()?.let { CompanionCapabilities.fromMap(CarPlayBridgeContract.bundleToMap(it)) }
            val session = runCatching { bridge.currentSessionState }
                .getOrNull()?.let { CompanionSessionState.fromMap(CarPlayBridgeContract.bundleToMap(it)) }
            val cfg = runCatching { bridge.config }
                .getOrNull()?.let { CompanionConfig.fromBundle(it) }
            currentListener?.onConnected(caps, session, cfg)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            val currentListener: CarPlayBridgeListener?
            synchronized(lock) {
                rawBinder?.let { runCatching { it.unlinkToDeath(deathRecipient, 0) } }
                service = null
                rawBinder = null
                currentListener = listener
            }
            currentListener?.onDisconnected(died = true, reason = "Serviço desconectado inesperadamente.")
        }

        override fun onBindingDied(name: ComponentName?) {
            onServiceDisconnected(name)
        }
    }

    override fun bind(listener: CarPlayBridgeListener): Boolean {
        synchronized(lock) {
            this.listener = listener
            if (service != null) return true
        }
        val intent = Intent(CarPlayBridgeContract.BIND_ACTION)
            .setPackage(CarPlayProviders.UPDATED_CARPLAY_PACKAGE)
        val ok = try {
            appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
        synchronized(lock) {
            bindingRequested = ok
        }
        return ok
    }

    override fun unbind() {
        val prevService: ICarPlayBridgeV1?
        val prevBinder: IBinder?
        val shouldUnbind: Boolean
        synchronized(lock) {
            prevService = service
            prevBinder = rawBinder
            shouldUnbind = bindingRequested
            service = null
            rawBinder = null
            bindingRequested = false
        }
        prevService?.let { runCatching { it.unregisterCallback(callbackStub) } }
        prevBinder?.let { runCatching { it.unlinkToDeath(deathRecipient, 0) } }
        if (shouldUnbind) {
            runCatching { appContext.unbindService(serviceConnection) }
        }
    }

    override fun isBound(): Boolean = service != null && (rawBinder?.isBinderAlive != false)

    override fun getProtocolVersion(): Int? = service?.let { runCatching { it.protocolVersion }.getOrNull() }

    override fun getCapabilities(): CompanionCapabilities? =
        service?.let { runCatching { it.capabilities }.getOrNull() }
            ?.let { CompanionCapabilities.fromMap(CarPlayBridgeContract.bundleToMap(it)) }

    override fun getCurrentSessionState(): CompanionSessionState? =
        service?.let { runCatching { it.currentSessionState }.getOrNull() }
            ?.let { CompanionSessionState.fromMap(CarPlayBridgeContract.bundleToMap(it)) }

    override fun getConfig(): CompanionConfig? =
        service?.let { runCatching { it.config }.getOrNull() }
            ?.let { CompanionConfig.fromBundle(it) }

    override fun applyConfig(config: CompanionConfig): Boolean =
        service?.let { runCatching { it.applyConfig(config.toBundle()) }.getOrDefault(false) } ?: false

    override fun openMainDisplay(): Boolean =
        service?.let { runCatching { it.openMainDisplay() }.getOrDefault(false) } ?: false

    override fun openSettings(): Boolean =
        service?.let { runCatching { it.openSettings() }.getOrDefault(false) } ?: false

    override fun connect(transportMode: Int): Boolean =
        service?.let { runCatching { it.connect(transportMode) }.getOrDefault(false) } ?: false

    override fun disconnect(): Boolean =
        service?.let { runCatching { it.disconnect() }.getOrDefault(false) } ?: false

    override fun prepareHandoverToStock(): Boolean =
        service?.let { runCatching { it.prepareHandoverToStock() }.getOrDefault(false) } ?: false

    override fun setClusterTarget(target: CompanionClusterTarget): Boolean =
        service?.let { runCatching { it.setClusterTarget(target.toBundle()) }.getOrDefault(false) } ?: false

    override fun releaseClusterTarget(): Boolean =
        service?.let { runCatching { it.releaseClusterTarget() }.getOrDefault(false) } ?: false

    override fun hasPendingReconnectChanges(): Boolean =
        service?.let { runCatching { it.hasPendingReconnectChanges() }.getOrDefault(false) } ?: false

    override fun reconnectSession(): Boolean =
        service?.let { runCatching { it.reconnectSession() }.getOrDefault(false) } ?: false

    override fun setClusterSurface(surface: Surface?, widthPx: Int, heightPx: Int, dpi: Int): Boolean =
        service?.let { runCatching { it.setClusterSurface(surface, widthPx, heightPx, dpi) }.getOrDefault(false) } ?: false

    override fun clearClusterSurface(): Boolean =
        service?.let { runCatching { it.clearClusterSurface() }.getOrDefault(false) } ?: false
}
