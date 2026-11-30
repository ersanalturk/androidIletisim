package com.example.p2p

import org.json.JSONObject

enum class TransportType {
    WIFI_DIRECT,
    BLUETOOTH
}

enum class ConnectionPhase {
    IDLE,
    DISCOVERING,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class DiscoveredPeer(
    val id: String,
    val name: String,
    val address: String,
    val transport: TransportType,
    val statusLabel: String,
    val isGroupOwner: Boolean = false,
    val isPaired: Boolean = false
)

data class ConnectedSessionInfo(
    val peerId: String,
    val peerName: String,
    val peerAddress: String,
    val transport: TransportType,
    val hostIp: String? = null,
    val isHost: Boolean = false
)

sealed interface P2pPacket {
    fun toJsonLine(): String

    data class Hello(
        val nodeId: String,
        val name: String
    ) : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "HELLO")
            put("nodeId", nodeId)
            put("name", name)
        }.toString()
    }

    data class Message(
        val messageId: String,
        val senderId: String,
        val senderName: String,
        val text: String,
        val imageBase64: String? = null,
        val timestamp: Long
    ) : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "MSG")
            put("messageId", messageId)
            put("senderId", senderId)
            put("senderName", senderName)
            put("text", text)
            if (imageBase64 != null) put("imageBase64", imageBase64)
            put("timestamp", timestamp)
        }.toString()
    }

    data class Ack(
        val messageId: String
    ) : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "ACK")
            put("messageId", messageId)
        }.toString()
    }

    data class Typing(
        val isTyping: Boolean
    ) : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "TYPING")
            put("isTyping", isTyping)
        }.toString()
    }

    data object Ping : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "PING")
        }.toString()
    }

    data object Pong : P2pPacket {
        override fun toJsonLine(): String = JSONObject().apply {
            put("type", "PONG")
        }.toString()
    }

    companion object {
        fun fromJsonLine(line: String): P2pPacket? {
            return runCatching {
                val obj = JSONObject(line)
                when (obj.optString("type")) {
                    "HELLO" -> Hello(
                        nodeId = obj.optString("nodeId"),
                        name = obj.optString("name", "Bilinmeyen Cihaz")
                    )
                    "MSG" -> Message(
                        messageId = obj.optString("messageId"),
                        senderId = obj.optString("senderId"),
                        senderName = obj.optString("senderName", "Cihaz"),
                        text = obj.optString("text", ""),
                        imageBase64 = if (obj.has("imageBase64") && !obj.isNull("imageBase64")) {
                            obj.optString("imageBase64").takeIf { it.isNotBlank() }
                        } else null,
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                    "ACK" -> Ack(messageId = obj.optString("messageId"))
                    "TYPING" -> Typing(isTyping = obj.optBoolean("isTyping", false))
                    "PING" -> Ping
                    "PONG" -> Pong
                    else -> null
                }
            }.getOrNull()
        }
    }
}
