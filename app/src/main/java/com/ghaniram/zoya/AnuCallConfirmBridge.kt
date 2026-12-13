package com.ghaniram.zoya

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Coordinates explicit user confirmation before Anu places any outgoing phone call. */
object AnuCallConfirmBridge {
    data class PendingCall(
        val displayName: String,
        val phoneNumber: String
    )

    private val _pendingCall = MutableStateFlow<PendingCall?>(null)
    val pendingCall: StateFlow<PendingCall?> = _pendingCall

    fun requestConfirmation(displayName: String, phoneNumber: String) {
        _pendingCall.value = PendingCall(displayName, phoneNumber)
    }

    fun clear() {
        _pendingCall.value = null
    }
}
