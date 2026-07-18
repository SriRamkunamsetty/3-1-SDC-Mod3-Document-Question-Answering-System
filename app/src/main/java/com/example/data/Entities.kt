package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val content: String,
    val charCount: Int,
    val timestamp: Long = System.currentTimeMillis(),
    val indexStatus: String = "READY", // "INDEXING", "READY", "ERROR"
    val indexError: String? = null
)

@Entity(
    tableName = "chunks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val documentId: Int,
    val text: String,
    val chunkIndex: Int,
    val embeddingJson: String // Serialized Float list using helper functions
) {
    fun getEmbedding(): List<Float> {
        val clean = embeddingJson.trim().removeSurrounding("[", "]")
        if (clean.isEmpty()) return emptyList()
        return clean.split(",").mapNotNull { it.trim().toFloatOrNull() }
    }

    companion object {
        fun fromEmbedding(documentId: Int, text: String, chunkIndex: Int, embedding: List<Float>): ChunkEntity {
            return ChunkEntity(
                documentId = documentId,
                text = text,
                chunkIndex = chunkIndex,
                embeddingJson = embedding.joinToString(",", prefix = "[", postfix = "]")
            )
        }
    }
}

@Entity(tableName = "chat_messages")
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val role: String, // "USER" or "MODEL"
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val sourcesJson: String = "" // Delimited by "|||"
) {
    fun getSources(): List<String> {
        if (sourcesJson.isEmpty()) return emptyList()
        return sourcesJson.split("|||")
    }

    companion object {
        fun create(role: String, message: String, sources: List<String> = emptyList()): ChatEntity {
            return ChatEntity(
                role = role,
                message = message,
                sourcesJson = sources.joinToString("|||")
            )
        }
    }
}
