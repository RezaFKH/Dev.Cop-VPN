package com.devcop.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.devcop.app.data.AppSettings
import com.devcop.app.data.DevCopRepository
import com.devcop.app.data.ProxyNode
import com.devcop.app.data.ProxyUser
import com.devcop.app.data.TrafficDaily
import kotlinx.coroutines.flow.StateFlow

class DevCopViewModel : ViewModel() {
    private val repository = DevCopRepository()

    val users: StateFlow<List<ProxyUser>> = repository.users
    val nodes: StateFlow<List<ProxyNode>> = repository.nodes
    val trafficStats: StateFlow<List<TrafficDaily>> = repository.trafficStats
    val settings: StateFlow<AppSettings> = repository.settings

    fun addUser(name: String, email: String, trafficLimit: Double, expiryDate: String, protocol: String) {
        repository.addUser(name, email, trafficLimit, expiryDate, protocol)
    }

    fun toggleUserStatus(userId: String) {
        repository.toggleUserStatus(userId)
    }

    fun deleteUser(userId: String) {
        repository.deleteUser(userId)
    }

    fun pingNodes() {
        repository.pingNodes()
    }

    fun updateSettings(newSettings: AppSettings) {
        repository.updateSettings(newSettings)
    }
}
