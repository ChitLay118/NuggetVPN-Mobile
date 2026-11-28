package org.rigbyfoundation.nuggetvpn.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.rigbyfoundation.nuggetvpn.data.models.*
import org.rigbyfoundation.nuggetvpn.data.network.NetworkClient
import org.rigbyfoundation.nuggetvpn.data.repository.ProfileRepository
import org.rigbyfoundation.nuggetvpn.data.repository.SettingsRepository
import org.rigbyfoundation.nuggetvpn.util.OnlineServerParser
import org.rigbyfoundation.nuggetvpn.util.PingManager
import org.rigbyfoundation.nuggetvpn.util.ProxyParser
import org.rigbyfoundation.nuggetvpn.vpn.ConfigBuilder
import org.rigbyfoundation.nuggetvpn.vpn.NuggetVpnService
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val profileRepo = ProfileRepository(application)
    private val settingsRepo = SettingsRepository(application)

    // Profiles
    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    // Settings
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    // Theme
    val themeFlow = settingsRepo.themeFlow

    // Selection state
    private val _selectedConfigDomain = MutableStateFlow("all")
    val selectedConfigDomain: StateFlow<String> = _selectedConfigDomain.asStateFlow()

    private val _selectedProfileId = MutableStateFlow("")
    val selectedProfileId: StateFlow<String> = _selectedProfileId.asStateFlow()

    private val _selectedProxyMode = MutableStateFlow("manual")
    val selectedProxyMode: StateFlow<String> = _selectedProxyMode.asStateFlow()

    // Pings
    private val _profilePings = MutableStateFlow<Map<String, Long?>>(emptyMap())
    val profilePings: StateFlow<Map<String, Long?>> = _profilePings.asStateFlow()

    // IP info
    private val _ipInfo = MutableStateFlow<IpInfo?>(null)
    val ipInfo: StateFlow<IpInfo?> = _ipInfo.asStateFlow()

    private val _isCheckingIp = MutableStateFlow(false)
    val isCheckingIp: StateFlow<Boolean> = _isCheckingIp.asStateFlow()

    // Logs
    private val _logs = MutableStateFlow<List<String>>(listOf("System initialized.", "Waiting for commands..."))
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _logLimit = MutableStateFlow(500)
    val logLimit: StateFlow<Int> = _logLimit.asStateFlow()

    // VPN State
    val vpnState = NuggetVpnService.vpnState

    // Connection duration
    private val _connectionDuration = MutableStateFlow(0L)
    val connectionDuration: StateFlow<Long> = _connectionDuration.asStateFlow()

    // Traffic
    val trafficStats = NuggetVpnService.trafficStats

    // Onboarding
    private val _showOnboarding = MutableStateFlow(false)
    val showOnboarding: StateFlow<Boolean> = _showOnboarding.asStateFlow()

    // Add modal
    private val _showAddSheet = MutableStateFlow(false)
    val showAddSheet: StateFlow<Boolean> = _showAddSheet.asStateFlow()

    // Online Free Servers
    private val _onlineServerGroups = MutableStateFlow<List<CountryServerGroup>>(emptyList())
    val onlineServerGroups: StateFlow<List<CountryServerGroup>> = _onlineServerGroups.asStateFlow()

    private val _isLoadingOnlineServers = MutableStateFlow(false)
    val isLoadingOnlineServers: StateFlow<Boolean> = _isLoadingOnlineServers.asStateFlow()

    private val _onlineServersError = MutableStateFlow<String?>(null)
    val onlineServersError: StateFlow<String?> = _onlineServersError.asStateFlow()

    private val _showOnlineServersSheet = MutableStateFlow(false)
    val showOnlineServersSheet: StateFlow<Boolean> = _showOnlineServersSheet.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _isSyncingFreeServers = MutableStateFlow(false)
    val isSyncingFreeServers: StateFlow<Boolean> = _isSyncingFreeServers.asStateFlow()

    // Active tab
    private val _activeTab = MutableStateFlow("connection")
    val activeTab: StateFlow<String> = _activeTab.asStateFlow()

    // Error state
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // Remote App Control (Kill switch & In-App Update)
    private val _appControlConfig = MutableStateFlow<AppControlConfig?>(null)
    val appControlConfig: StateFlow<AppControlConfig?> = _appControlConfig.asStateFlow()

    private val _updateDialogDismissed = MutableStateFlow(false)
    val updateDialogDismissed: StateFlow<Boolean> = _updateDialogDismissed.asStateFlow()

    // Config sources (computed)
    val sources: StateFlow<List<ConfigSource>> = _profiles.map { profiles ->
        val sources = mutableListOf<ConfigSource>()
        val grouped = profiles.groupBy { it.sourceDomain }

        grouped.forEach { (domain, domainProfiles) ->
            if (domain == "local") {
                domainProfiles.forEach { profile ->
                    sources.add(ConfigSource.SingleProfile(
                        key = profile.id,
                        label = profile.name,
                        detail = "${profile.protocol} • ${profile.server}",
                        profileId = profile.id
                    ))
                }
            } else {
                sources.add(ConfigSource.Subscription(
                    key = domain,
                    domain = domain,
                    label = domain,
                    detail = "${domainProfiles.size} proxies",
                    count = domainProfiles.size
                ))
            }
        }
        sources
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var lastStartupCheckMs: Long = 0L

    init {
        lastStartupCheckMs = System.currentTimeMillis()
        viewModelScope.launch {
            checkAppConfig()
        }

        viewModelScope.launch {
            loadProfiles()
            loadSettings()
            checkAllServersInBackground()
            autoRefreshSubscriptionsIfDue()
        }

        // Collect VPN logs
        viewModelScope.launch {
            NuggetVpnService.logs.collect { log ->
                val current = _logs.value.toMutableList()
                current.add(log)
                val limit = _logLimit.value
                if (current.size > limit) {
                    _logs.value = current.takeLast(limit)
                } else {
                    _logs.value = current
                }
            }
        }

        // Duration ticker
        viewModelScope.launch {
            while (true) {
                delay(1000)
                if (vpnState.value == VpnState.CONNECTED) {
                    _connectionDuration.value = NuggetVpnService.connectionDuration
                }
            }
        }
    }

    private suspend fun loadProfiles() {
        _profiles.value = profileRepo.loadProfiles()
        if (_selectedProfileId.value.isEmpty() && _profiles.value.isNotEmpty()) {
            _selectedProfileId.value = _profiles.value.first().id
        }
    }

    private suspend fun loadSettings() {
        _settings.value = settingsRepo.loadSettings()
        if (!_settings.value.skipAuth && _settings.value.authToken == null) {
            _showOnboarding.value = true
        }
    }

    fun setActiveTab(tab: String) { _activeTab.value = tab }
    fun setShowAddSheet(show: Boolean) { _showAddSheet.value = show }
    fun setShowOnlineServersSheet(show: Boolean) {
        _showOnlineServersSheet.value = show
        if (show && _onlineServerGroups.value.isEmpty() && !_isLoadingOnlineServers.value) {
            fetchOnlineServers(silent = false)
        }
    }

    fun fetchOnlineServers(silent: Boolean = false) {
        viewModelScope.launch {
            _isLoadingOnlineServers.value = true
            _onlineServersError.value = null
            if (!silent) addLog("Fetching online free servers...")

            val result = NetworkClient.fetchFreeServers(NetworkClient.ALL_SERVERS_URL)
            result.onSuccess { rawContent ->
                val groups = OnlineServerParser.parse(rawContent)
                _onlineServerGroups.value = groups
                _isLoadingOnlineServers.value = false
                val total = groups.sumOf { it.servers.size }
                addLog("Loaded $total free servers across ${groups.size} countries.")
                if (!silent) {
                    _toastMessage.emit("Loaded $total free servers")
                }
            }.onFailure { err ->
                _isLoadingOnlineServers.value = false
                val msg = err.message ?: "Failed to fetch online servers"
                _onlineServersError.value = msg
                addLog("Failed to fetch free servers: $msg")
                if (!silent) {
                    _toastMessage.emit("Failed to load online servers: $msg")
                }
            }
        }
    }

    fun connectWithOnlineServer(server: OnlineServer) {
        viewModelScope.launch {
            try {
                // Find existing profile with this exact key or create a new one
                val existing = _profiles.value.find { it.configLink.trim() == server.key.trim() }
                val profile = if (existing != null) {
                    existing
                } else {
                    val parsed = ProxyParser.parseProfileFromLink(
                        link = server.key.trim(),
                        name = server.name,
                        sourceDomain = "Online Servers"
                    ) ?: throw Exception("Failed to parse server key")
                    profileRepo.addProfile(parsed)
                    loadProfiles()
                    parsed
                }

                _selectedProfileId.value = profile.id
                _selectedProxyMode.value = "manual"
                _selectedConfigDomain.value = "all"
                addLog("Selected online server: ${profile.name}")
                _toastMessage.emit("Connecting to ${profile.name}...")

                // If currently connected or connecting, stop before reconnecting
                val context = getApplication<Application>()
                if (vpnState.value == VpnState.CONNECTED || vpnState.value == VpnState.CONNECTING) {
                    NuggetVpnService.stop(context)
                    delay(300)
                }

                val config = ConfigBuilder.buildConfig(
                    profile = profile,
                    settings = _settings.value,
                    allProfiles = _profiles.value
                )

                addLog("Starting VPN with profile '${profile.name}'...")
                val prepareIntent = NuggetVpnService.prepare(context)
                if (prepareIntent != null) {
                    _error.value = "VPN_PERMISSION_NEEDED"
                    return@launch
                }

                NuggetVpnService.start(context, config)
            } catch (e: Exception) {
                _error.value = e.message
                _toastMessage.emit("Connection error: ${e.message}")
                addLog("Failed to connect online server: ${e.message}")
            }
        }
    }

    fun syncFreeMultiProtocolServers(silent: Boolean = false) {
        viewModelScope.launch {
            _isSyncingFreeServers.value = true
            try {
                if (!silent) addLog("Syncing free servers from all_servers.txt...")
                val content = NetworkClient.importSubscription(NetworkClient.ALL_SERVERS_URL).getOrThrow()
                val domain = "Free Servers"

                // Delete old profiles from this free source
                profileRepo.deleteProfilesBySource(domain)

                val newProfiles = ProxyParser.parseSubscription(content, domain)
                if (newProfiles.isEmpty()) {
                    _isSyncingFreeServers.value = false
                    if (!silent) {
                        _toastMessage.emit("No valid profiles found in subscription")
                    }
                    return@launch
                }

                val current = profileRepo.loadProfiles().toMutableList()
                current.addAll(newProfiles)
                profileRepo.saveProfiles(current)
                loadProfiles()

                if (_selectedProfileId.value.isEmpty() && newProfiles.isNotEmpty()) {
                    _selectedProfileId.value = newProfiles.first().id
                }

                val updatedTimestamps = _settings.value.subscriptionLastUpdated.toMutableMap()
                updatedTimestamps[domain] = System.currentTimeMillis()
                updateSettings(_settings.value.copy(subscriptionLastUpdated = updatedTimestamps))

                _isSyncingFreeServers.value = false
                addLog("Synced ${newProfiles.size} free multi-protocol servers.")
                if (!silent) {
                    _toastMessage.emit("Synced ${newProfiles.size} free servers!")
                }
            } catch (e: Exception) {
                _isSyncingFreeServers.value = false
                val msg = e.message ?: "Failed to sync free servers"
                addLog("Sync failed: $msg")
                if (!silent) {
                    _toastMessage.emit("Sync failed: $msg")
                }
            }
        }
    }

    fun checkRemoteStartupConfigAndServers(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastStartupCheckMs < 10_000L) return
        lastStartupCheckMs = now

        viewModelScope.launch {
            checkAppConfig()
        }
        viewModelScope.launch {
            checkAllServersInBackground()
        }
    }

    private suspend fun checkAllServersInBackground() {
        NetworkClient.fetchFreeServers(NetworkClient.ALL_SERVERS_URL).onSuccess { rawContent ->
            val groups = OnlineServerParser.parse(rawContent)
            _onlineServerGroups.value = groups
            _onlineServersError.value = null

            val domain = "Free Servers"
            val newProfiles = ProxyParser.parseSubscription(rawContent, domain)
            if (newProfiles.isNotEmpty()) {
                val allExisting = profileRepo.loadProfiles()
                val existingFree = allExisting.filter { it.sourceDomain == domain }
                val existingKeys = existingFree.map { it.configLink.trim() }
                val newKeys = newProfiles.map { it.configLink.trim() }

                if (existingKeys != newKeys) {
                    val prevSelectedId = _selectedProfileId.value
                    val prevSelectedKey = allExisting.find { it.id == prevSelectedId }?.configLink?.trim()

                    val updatedList = allExisting.filter { it.sourceDomain != domain }.toMutableList()
                    updatedList.addAll(newProfiles)
                    profileRepo.saveProfiles(updatedList)
                    loadProfiles()

                    if (prevSelectedKey != null) {
                        val matched = newProfiles.find { it.configLink.trim() == prevSelectedKey }
                        if (matched != null) {
                            _selectedProfileId.value = matched.id
                        }
                    } else if (_selectedProfileId.value.isEmpty()) {
                        _selectedProfileId.value = newProfiles.first().id
                    }
                }

                val updatedTimestamps = _settings.value.subscriptionLastUpdated.toMutableMap()
                updatedTimestamps[domain] = System.currentTimeMillis()
                updateSettings(_settings.value.copy(subscriptionLastUpdated = updatedTimestamps))
            }
        }
    }

    private suspend fun checkAppConfig() {
        NetworkClient.fetchAppConfig().onSuccess { config ->
            _appControlConfig.value = config
        }
        // Fail silently if offline so users can continue using local profiles
    }

    fun dismissUpdateDialog() {
        _updateDialogDismissed.value = true
    }

    private fun autoRefreshSubscriptionsIfDue() {
        val currentSettings = _settings.value
        val intervalHours = currentSettings.autoUpdateIntervalHours
        if (intervalHours <= 0) return

        val intervalMs = intervalHours * 3600_000L
        val now = System.currentTimeMillis()

        // Refresh Free Servers if due and previously synced or present
        val hasFreeServers = _profiles.value.any { it.sourceDomain == "Free Servers" }
        val lastFreeSync = currentSettings.subscriptionLastUpdated["Free Servers"] ?: 0L
        if (hasFreeServers && now - lastFreeSync >= intervalMs) {
            syncFreeMultiProtocolServers(silent = true)
        }

        // Refresh saved custom subscriptions if due
        currentSettings.subscriptionUrls.forEach { (domain, url) ->
            val lastUpdated = currentSettings.subscriptionLastUpdated[domain] ?: 0L
            if (now - lastUpdated >= intervalMs) {
                importSubscription(url, silent = true)
            }
        }
    }

    fun setLogLimit(limit: Int) { _logLimit.value = limit }
    fun clearError() { _error.value = null }

    fun selectSource(source: ConfigSource) {
        _selectedConfigDomain.value = source.domain
        if (source is ConfigSource.SingleProfile) {
            _selectedProfileId.value = source.profileId
        }
    }

    fun selectProxy(id: String) {
        _selectedProfileId.value = id
        _selectedProxyMode.value = "manual"
    }

    fun selectAutoProxy() {
        _selectedProxyMode.value = "auto"
        val pings = _profilePings.value
        val filtered = _profiles.value
            .filter { pings[it.id] != null }
            .minByOrNull { pings[it.id]!! }
        if (filtered != null) {
            _selectedProfileId.value = filtered.id
        }
    }

    fun addProfile(name: String, link: String) {
        viewModelScope.launch {
            try {
                val profile = ProxyParser.parseProfileFromLink(link, name.ifEmpty { null })
                    ?: throw Exception("Failed to parse profile link")
                profileRepo.addProfile(profile)
                loadProfiles()
                addLog("Profile '${profile.name}' added successfully.")
            } catch (e: Exception) {
                _error.value = e.message
            }
        }
    }

    fun importSubscription(url: String, silent: Boolean = false) {
        viewModelScope.launch {
            try {
                if (!silent) addLog("Importing subscription from $url...")
                val content = NetworkClient.importSubscription(url).getOrThrow()
                val domain = try {
                    java.net.URI(url).host ?: url
                } catch (e: Exception) { url }

                // Delete old profiles from same source
                profileRepo.deleteProfilesBySource(domain)

                val profiles = ProxyParser.parseSubscription(content, domain)
                if (profiles.isEmpty()) throw Exception("No valid profiles found in subscription")

                val current = profileRepo.loadProfiles().toMutableList()
                current.addAll(profiles)
                profileRepo.saveProfiles(current)
                loadProfiles()

                val updatedUrls = _settings.value.subscriptionUrls.toMutableMap()
                updatedUrls[domain] = url
                val updatedTimestamps = _settings.value.subscriptionLastUpdated.toMutableMap()
                updatedTimestamps[domain] = System.currentTimeMillis()
                updateSettings(
                    _settings.value.copy(
                        subscriptionUrls = updatedUrls,
                        subscriptionLastUpdated = updatedTimestamps
                    )
                )

                addLog("Imported ${profiles.size} profiles from $domain")
                if (!silent) {
                    _toastMessage.emit("Imported ${profiles.size} profiles from $domain")
                }
            } catch (e: Exception) {
                if (!silent) {
                    _error.value = e.message
                    _toastMessage.emit("Import failed: ${e.message}")
                }
                addLog("Import failed: ${e.message}")
            }
        }
    }

    fun deleteSource(source: ConfigSource) {
        viewModelScope.launch {
            when (source) {
                is ConfigSource.SingleProfile -> {
                    profileRepo.deleteProfile(source.profileId)
                    addLog("Profile '${source.label}' deleted.")
                }
                is ConfigSource.Subscription -> {
                    profileRepo.deleteProfilesBySource(source.domain)
                    addLog("Subscription '${source.domain}' deleted.")
                }
            }
            loadProfiles()
        }
    }

    fun toggleVpn() {
        val context = getApplication<Application>()
        viewModelScope.launch {
            if (vpnState.value == VpnState.CONNECTED || vpnState.value == VpnState.CONNECTING) {
                NuggetVpnService.stop(context)
                addLog("VPN disconnected.")
            } else {
                val profileId = _selectedProfileId.value
                val profile = _profiles.value.find { it.id == profileId }
                if (profile == null) {
                    _error.value = "No profile selected"
                    return@launch
                }

                val config = ConfigBuilder.buildConfig(
                    profile = profile,
                    settings = _settings.value,
                    allProfiles = _profiles.value
                )

                addLog("Starting VPN with profile '${profile.name}'...")

                // Check if VPN permission is granted
                val prepareIntent = NuggetVpnService.prepare(context)
                if (prepareIntent != null) {
                    // Need to request VPN permission from Activity
                    _error.value = "VPN_PERMISSION_NEEDED"
                    return@launch
                }

                NuggetVpnService.start(context, config)
            }
        }
    }

    fun refreshPings() {
        viewModelScope.launch {
            val currentProfiles = _profiles.value.let { profiles ->
                val domain = _selectedConfigDomain.value
                if (domain == "all") profiles else profiles.filter { it.sourceDomain == domain }
            }
            addLog("Pinging ${currentProfiles.size} profiles...")
            val pings = PingManager.pingProfiles(currentProfiles)
            val pingMap = pings.associate { it.id to it.pingMs }
            _profilePings.value = _profilePings.value + pingMap
            addLog("Ping complete.")
        }
    }

    fun checkIp() {
        viewModelScope.launch {
            _isCheckingIp.value = true
            val result = NetworkClient.checkIp()
            _ipInfo.value = result.getOrNull()
            _isCheckingIp.value = false
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        viewModelScope.launch {
            _settings.value = newSettings
            settingsRepo.saveSettings(newSettings)
        }
    }

    fun setTheme(theme: String) {
        viewModelScope.launch {
            settingsRepo.setTheme(theme)
        }
    }

    fun completeOnboarding() {
        _showOnboarding.value = false
    }

    fun skipOnboarding() {
        viewModelScope.launch {
            val newSettings = _settings.value.copy(skipAuth = true)
            updateSettings(newSettings)
            _showOnboarding.value = false
        }
    }

    fun login(server: String, username: String, password: String) {
        viewModelScope.launch {
            val result = NetworkClient.login(server, username, password)
            result.onSuccess { token ->
                val newSettings = _settings.value.copy(
                    authServer = server,
                    authToken = token,
                    skipAuth = false
                )
                updateSettings(newSettings)
                _showOnboarding.value = false
                addLog("Logged in to $server")
            }.onFailure { e ->
                _error.value = e.message
            }
        }
    }

    fun register(server: String, username: String, password: String) {
        viewModelScope.launch {
            val result = NetworkClient.register(server, username, password)
            result.onSuccess { token ->
                val newSettings = _settings.value.copy(
                    authServer = server,
                    authToken = token,
                    skipAuth = false
                )
                updateSettings(newSettings)
                _showOnboarding.value = false
                addLog("Registered on $server")
            }.onFailure { e ->
                _error.value = e.message
            }
        }
    }

    fun pushProfiles() {
        viewModelScope.launch {
            val result = NetworkClient.pushProfiles(_settings.value, _profiles.value)
            result.onSuccess { addLog("Profiles synced to server.") }
                .onFailure { addLog("Sync failed: ${it.message}") }
        }
    }

    fun pullProfiles() {
        viewModelScope.launch {
            val result = NetworkClient.pullProfiles(_settings.value)
            result.onSuccess { profiles ->
                profileRepo.saveProfiles(profiles)
                loadProfiles()
                addLog("Pulled ${profiles.size} profiles from server.")
            }.onFailure { addLog("Pull failed: ${it.message}") }
        }
    }

    fun disconnectSync() {
        viewModelScope.launch {
            val newSettings = _settings.value.copy(authServer = null, authToken = null)
            updateSettings(newSettings)
            addLog("Disconnected from sync server.")
        }
    }

    fun exportLogs(): String = _logs.value.joinToString("\n")

    private fun addLog(message: String) {
        val current = _logs.value.toMutableList()
        current.add(message)
        _logs.value = current
    }
}
