package com.devcop.app.data

data class ProxyUser(
    val id: String,
    val name: String,
    val email: String,
    val trafficUsedGB: Double,
    val trafficLimitGB: Double,
    val expiryDate: String,
    val protocol: String, // VLESS, Trojan, VMess
    val isActive: Boolean,
    val subscriptionToken: String
)

data class ProxyNode(
    val id: String,
    val name: String,
    val countryCode: String, // DE, NL, US, FR
    val address: String,
    val port: Int,
    val protocol: String,
    val pingMs: Int,
    val loadPercentage: Int,
    val isOnline: Boolean
)

data class TrafficDaily(
    val day: String,
    val downloadGB: Double,
    val uploadGB: Double
)

data class AppSettings(
    val cloudflareWorkerUrl: String,
    val telegramBotToken: String,
    val autoSync: Boolean,
    val darkMode: Boolean
)
