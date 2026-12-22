package com.example.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class ProviderWithModelsEntity(
    @Embedded val provider: ProviderEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "providerId"
    )
    val models: List<ModelEntity>
)

@Dao
interface ProviderDao {
    @Transaction
    @Query("SELECT * FROM providers ORDER BY createdAt DESC")
    fun observeProvidersWithModels(): Flow<List<ProviderWithModelsEntity>>

    @Transaction
    @Query("SELECT * FROM providers ORDER BY createdAt DESC")
    suspend fun getProvidersWithModelsOnce(): List<ProviderWithModelsEntity>

    @Query("SELECT * FROM providers WHERE id = :id LIMIT 1")
    suspend fun getProviderById(id: String): ProviderEntity?

    @Upsert
    suspend fun upsertProvider(provider: ProviderEntity)

    @Upsert
    suspend fun upsertModels(models: List<ModelEntity>)

    @Query("DELETE FROM models WHERE providerId = :providerId")
    suspend fun deleteModelsForProvider(providerId: String)

    @Query("DELETE FROM providers WHERE id = :providerId")
    suspend fun deleteProvider(providerId: String)

    @Transaction
    suspend fun replaceProviderModels(providerId: String, models: List<ModelEntity>) {
        deleteModelsForProvider(providerId)
        upsertModels(models)
    }
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query(
        """
        SELECT DISTINCT c.* FROM conversations c
        LEFT JOIN messages m ON c.id = m.conversationId
        WHERE c.title LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR c.previewText LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR m.content LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR m.thinkingContent LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR m.skillCommand LIKE '%' || :escapedQuery || '%' ESCAPE '\'
        ORDER BY c.isPinned DESC, c.updatedAt DESC
        """
    )
    fun searchConversations(escapedQuery: String): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversation(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id IN (:ids)")
    suspend fun getConversationsByIds(ids: List<String>): List<ConversationEntity>

    @Query("SELECT id FROM conversations WHERE id IN (:ids)")
    suspend fun getExistingIds(ids: List<String>): List<String>

    @Upsert
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Upsert
    suspend fun upsertConversations(conversations: List<ConversationEntity>)

    @Query("UPDATE conversations SET updatedAt = :updatedAt, previewText = CASE WHEN :previewText != '' THEN :previewText ELSE previewText END WHERE id = :id")
    suspend fun updatePreview(id: String, updatedAt: Long, previewText: String)

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameConversation(id: String, title: String, updatedAt: Long)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE conversations SET providerId = :providerId, modelId = :modelId, thinkModeEnabled = :thinkMode, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateModelSelection(id: String, providerId: String?, modelId: String?, thinkMode: Boolean, updatedAt: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)
}

data class ConversationMatchSnippet(
    val conversationId: String,
    val content: String
)

data class ConversationMessageCount(
    val conversationId: String,
    val messageCount: Int
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query(
        """
        SELECT conversationId, content FROM messages
        WHERE content LIKE '%' || :escapedQuery || '%' ESCAPE '\'
        ORDER BY createdAt DESC
        """
    )
    fun observeMatchingSnippets(escapedQuery: String): Flow<List<ConversationMatchSnippet>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getMessagesOnce(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId IN (:conversationIds) ORDER BY createdAt ASC")
    suspend fun getMessagesForConversationsOnce(conversationIds: List<String>): List<MessageEntity>

    @Query("SELECT conversationId, COUNT(*) AS messageCount FROM messages GROUP BY conversationId")
    fun observeMessageCounts(): Flow<List<ConversationMessageCount>>

    @Upsert
    suspend fun upsertMessage(message: MessageEntity)

    @Upsert
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("DELETE FROM messages WHERE id IN (:messageIds)")
    suspend fun deleteMessagesByIds(messageIds: List<String>)

    @Transaction
    suspend fun replaceMessageAndDeleteFollowing(
        editedMessage: MessageEntity,
        followingIdsToDelete: List<String>
    ) {
        if (followingIdsToDelete.isNotEmpty()) {
            deleteMessagesByIds(followingIdsToDelete)
        }
        upsertMessage(editedMessage)
    }

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesForConversation(conversationId: String)
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM skills ORDER BY commandName ASC")
    fun observeSkills(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM skills ORDER BY commandName ASC")
    suspend fun getSkillsOnce(): List<SkillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSkill(skill: SkillEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSkills(skills: List<SkillEntity>)

    @Query("DELETE FROM skills WHERE id = :skillId")
    suspend fun deleteSkill(skillId: String)
}
