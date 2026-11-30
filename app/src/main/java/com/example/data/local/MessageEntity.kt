package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MessageDeliveryStatus {
    SENDING,
    SENT,
    DELIVERED,
    FAILED
}

@Entity(
    tableName = "messages",
    indices = [Index(value = ["peerId", "timestamp"])]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val senderName: String,
    val text: String,
    val imageBase64: String? = null,
    val isFromMe: Boolean,
    val timestamp: Long,
    val status: String = MessageDeliveryStatus.SENT.name
)
