package com.devcop.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class DevCopRepository {

    private val _users = MutableStateFlow(
        listOf(
            ProxyUser(
                id = "1",
                name = "Alex Developer",
                email = "alex@devcop.io",
                trafficUsedGB = 45.2,
                trafficLimitGB = 100.0,
                expiryDate = "2026-12-31",
                protocol = "VLESS Reality",
                isActive = true,
                subscriptionToken = "vless://sub-alex-998123"
            ),
            ProxyUser(
                id = "2",
                name = "Sarah DevOps",
                email = "sarah@devcop.io",
                trafficUsedGB = 180.5,
                trafficLimitGB = 200.0,
                expiryDate = "2026-11-15",
                protocol = "Trojan",
                isActive = true,
                subscriptionToken = "trojan://sub-sarah-441092"
            ),
            ProxyUser(
                id = "3",
                name = "Michael SecOps",
                email = "michael@devcop.io",
                trafficUsedGB = 310.0,
                trafficLimitGB = 300.0,
                expiryDate = "2026-10-01",
                protocol = "VMess",
                isActive = false,
                subscriptionToken = "vmess://sub-michael-773182"
            ),
            ProxyUser(
                id = "4",
                name = "Elena Cloud",
                email = "elena@devcop.io",
                trafficUsedGB = 12.8,
                trafficLimitGB = 150.0,
                expiryDate = "2027-03-20",
                protocol = "VLESS Reality",
                isActive = true,
                subscriptionToken = "vless://sub-elena-339211"
            )
        )
    )
    val users: StateFlow<List<ProxyUser>> = _users.asStateFlow()

    private val _nodes = MutableStateFlow(
        listOf(
            ProxyNode(
                id = "n1",
                name = "Germany - Frankfurt 01",
                countryCode = "DE",
                address = "de1.devcop.workers.dev",
                port = 443,
                protocol = "VLESS Reality",
                pingMs = 45,
                loadPercentage = 62,
                isOnline = true
            ),
            ProxyNode(
                id = "n2",
                name = "Netherlands - Amsterdam 02",
                countryCode = "NL",
                address = "nl2.devcop.workers.dev",
                port = 443,
                protocol = "Trojan",
                pingMs = 52,
                loadPercentage = 78,
                isOnline = true
            ),
            ProxyNode(
                id = "n3",
                name = "United States - New York 01",
                countryCode = "US",
                address = "us1.devcop.workers.dev",
                port = 443,
                protocol = "VMess",
                pingMs = 120,
                loadPercentage = 44,
                isOnline = true
            ),
            ProxyNode(
                id = "n4",
                name = "France - Paris 01",
                countryCode = "FR",
                address = "fr1.devcop.workers.dev",
                port = 443,
                protocol = "VLESS Reality",
                pingMs = 58,
                loadPercentage = 91,
                isOnline = false
            )
        )
    )
    val nodes: StateFlow<List<ProxyNode>> = _nodes.asStateFlow()

    private val _trafficStats = MutableStateFlow(
        listOf(
            TrafficDaily("Mon", 120.5, 45.2),
            TrafficDaily("Tue", 150.2, 58.1),
            TrafficDaily("Wed", 189.4, 72.3),
            TrafficDaily("Thu", 210.8, 85.0),
            TrafficDaily("Fri", 175.3, 64.9),
            TrafficDaily("Sat", 240.1, 98.4),
            TrafficDaily("Sun", 295.6, 112.2)
        )
    )
    val trafficStats: StateFlow<List<TrafficDaily>> = _trafficStats.asStateFlow()

    private val _settings = MutableStateFlow(
        AppSettings(
            cloudflareWorkerUrl = "https://devcop-api.workers.dev",
            telegramBotToken = "712938129:AAH_mock_token_xyz998",
            autoSync = true,
            darkMode = true
        )
    )
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun addUser(name: String, email: String, trafficLimit: Double, expiryDate: String, protocol: String) {
        val newUser = ProxyUser(
            id = UUID.randomUUID().toString().take(6),
            name = name,
            email = email,
            trafficUsedGB = 0.0,
            trafficLimitGB = trafficLimit,
            expiryDate = expiryDate,
            protocol = protocol,
            isActive = true,
            subscriptionToken = "vless://sub-${name.lowercase().replace(" ", "")}-${UUID.randomUUID().toString().take(6)}"
        )
        _users.value = _users.value + newUser
    }

    fun toggleUserStatus(userId: String) {
        _users.value = _users.value.map {
            if (it.id == userId) it.copy(isActive = !it.isActive) else it
        }
    }

    fun deleteUser(userId: String) {
        _users.value = _users.value.filter { it.id != userId }
    }

    fun pingNodes() {
        _nodes.value = _nodes.value.map { node ->
            val randomPing = (30..150).random()
            node.copy(pingMs = randomPing, isOnline = randomPing < 140)
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
    }
}
