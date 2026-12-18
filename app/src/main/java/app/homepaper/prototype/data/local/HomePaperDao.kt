package app.homepaper.prototype.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HomePaperDao {

    // --- Documents ---
    @Query("SELECT * FROM documents ORDER BY importedAtEpochMillis DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE isConfirmed = 0 ORDER BY importedAtEpochMillis DESC")
    fun observeUnconfirmedDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    fun observeDocumentById(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getDocumentById(id: Long): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DocumentEntity): Long

    @Update
    suspend fun updateDocument(doc: DocumentEntity)

    @Delete
    suspend fun deleteDocument(doc: DocumentEntity)

    @Query("SELECT * FROM documents ORDER BY importedAtEpochMillis DESC")
    suspend fun getAllDocumentsOnce(): List<DocumentEntity>

    @Query("DELETE FROM documents WHERE isDummy = 1")
    suspend fun deleteDummyDocuments()

    @Query("DELETE FROM documents")
    suspend fun deleteAllDocuments()

    // --- Facts ---
    @Query("SELECT * FROM facts WHERE isConfirmed = 1 ORDER BY category ASC, itemName ASC")
    fun observeConfirmedFacts(): Flow<List<FactEntity>>

    @Query("SELECT * FROM facts WHERE documentId = :documentId ORDER BY id ASC")
    fun observeFactsForDocument(documentId: Long): Flow<List<FactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(fact: FactEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFacts(facts: List<FactEntity>)

    @Update
    suspend fun updateFact(fact: FactEntity)

    @Query("DELETE FROM facts WHERE id = :id")
    suspend fun deleteFactById(id: Long)

    @Query("UPDATE facts SET isConfirmed = 1, needsReview = 0 WHERE documentId = :documentId")
    suspend fun confirmFactsForDocument(documentId: Long)

    @Query("SELECT * FROM facts ORDER BY id ASC")
    suspend fun getAllFactsOnce(): List<FactEntity>

    @Query("DELETE FROM facts WHERE isDummy = 1")
    suspend fun deleteDummyFacts()

    @Query("DELETE FROM facts")
    suspend fun deleteAllFacts()

    // --- Contacts ---
    @Query("SELECT * FROM contacts WHERE isConfirmed = 1 ORDER BY role ASC, name ASC")
    fun observeConfirmedContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE documentId = :documentId ORDER BY id ASC")
    fun observeContactsForDocument(documentId: Long): Flow<List<ContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: ContactEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContacts(contacts: List<ContactEntity>)

    @Update
    suspend fun updateContact(contact: ContactEntity)

    @Query("DELETE FROM contacts WHERE id = :id")
    suspend fun deleteContactById(id: Long)

    @Query("UPDATE contacts SET isConfirmed = 1, needsReview = 0 WHERE documentId = :documentId")
    suspend fun confirmContactsForDocument(documentId: Long)

    @Query("SELECT * FROM contacts ORDER BY id ASC")
    suspend fun getAllContactsOnce(): List<ContactEntity>

    @Query("DELETE FROM contacts WHERE isDummy = 1")
    suspend fun deleteDummyContacts()

    @Query("DELETE FROM contacts")
    suspend fun deleteAllContacts()

    // --- Schedule Rules ---
    @Query("SELECT * FROM schedule_rules WHERE isConfirmed = 1 ORDER BY category ASC, name ASC")
    fun observeConfirmedRules(): Flow<List<ScheduleRuleEntity>>

    @Query("SELECT * FROM schedule_rules WHERE isConfirmed = 1")
    suspend fun getConfirmedRulesOnce(): List<ScheduleRuleEntity>

    @Query("SELECT * FROM schedule_rules WHERE documentId = :documentId ORDER BY id ASC")
    fun observeRulesForDocument(documentId: Long): Flow<List<ScheduleRuleEntity>>

    @Query("SELECT * FROM schedule_rules WHERE documentId = :documentId ORDER BY id ASC")
    suspend fun getRulesForDocumentOnce(documentId: Long): List<ScheduleRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: ScheduleRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRules(rules: List<ScheduleRuleEntity>): List<Long>

    @Update
    suspend fun updateRule(rule: ScheduleRuleEntity)

    @Query("DELETE FROM schedule_rules WHERE id = :id")
    suspend fun deleteRuleById(id: Long)

    @Query("DELETE FROM schedule_rules WHERE id IN (:ids)")
    suspend fun deleteRulesByIds(ids: List<Long>)

    @Query("UPDATE schedule_rules SET isConfirmed = 1, needsReview = 0 WHERE documentId = :documentId")
    suspend fun confirmRulesForDocument(documentId: Long)

    @Query("UPDATE documents SET isConfirmed = 1 WHERE id = :documentId")
    suspend fun confirmDocumentById(documentId: Long)

    @Query("DELETE FROM schedule_rules WHERE isDummy = 1")
    suspend fun deleteDummyRules()

    @Query("DELETE FROM schedule_rules")
    suspend fun deleteAllRules()

    // --- Schedule Exceptions ---
    @Query("SELECT * FROM schedule_exceptions ORDER BY skipDateIso ASC")
    fun observeAllExceptions(): Flow<List<ScheduleExceptionEntity>>

    @Query("SELECT * FROM schedule_exceptions ORDER BY skipDateIso ASC")
    suspend fun getAllExceptionsOnce(): List<ScheduleExceptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertException(exception: ScheduleExceptionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExceptions(exceptions: List<ScheduleExceptionEntity>)

    @Query("DELETE FROM schedule_exceptions WHERE id = :id")
    suspend fun deleteExceptionById(id: Long)

    @Query("DELETE FROM schedule_exceptions WHERE ruleId = :ruleId")
    suspend fun deleteExceptionsForRule(ruleId: Long)

    @Query("DELETE FROM schedule_exceptions WHERE isDummy = 1")
    suspend fun deleteDummyExceptions()

    @Query("DELETE FROM schedule_exceptions")
    suspend fun deleteAllExceptions()

    @Query("SELECT * FROM schedule_rules")
    suspend fun getAllRulesOnce(): List<ScheduleRuleEntity>

    // --- Dummy presence check ---
    @Query("SELECT COUNT(*) FROM documents WHERE isDummy = 1")
    fun observeDummyDocumentCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM schedule_rules WHERE isDummy = 1")
    fun observeDummyRuleCount(): Flow<Int>

    // --- Feedback Memos (Local-only issue reports) ---
    @Query("SELECT * FROM feedback_memos ORDER BY createdAtEpochMillis DESC")
    fun observeFeedbackMemos(): Flow<List<FeedbackMemoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedbackMemo(memo: FeedbackMemoEntity): Long

    @Query("SELECT * FROM feedback_memos ORDER BY createdAtEpochMillis DESC")
    suspend fun getAllFeedbackMemosOnce(): List<FeedbackMemoEntity>

    @Query("DELETE FROM feedback_memos WHERE id = :id")
    suspend fun deleteFeedbackMemoById(id: Long)

    @Query("DELETE FROM feedback_memos")
    suspend fun deleteAllFeedbackMemos()

    // --- Municipality Catalog Cache ---
    @Query("SELECT * FROM municipality_catalog_cache ORDER BY isFictional ASC, prefecture ASC, displayName ASC")
    fun observeMunicipalityCatalog(): Flow<List<MunicipalityCatalogEntity>>

    @Query("SELECT * FROM municipality_catalog_cache ORDER BY isFictional ASC, prefecture ASC, displayName ASC")
    suspend fun getMunicipalityCatalogOnce(): List<MunicipalityCatalogEntity>

    @Query("SELECT MAX(fetchedAtEpochMillis) FROM municipality_catalog_cache")
    suspend fun getLatestCatalogFetchMillis(): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMunicipalityCatalog(items: List<MunicipalityCatalogEntity>)

    @Query("DELETE FROM municipality_catalog_cache")
    suspend fun clearMunicipalityCatalog()

    @Transaction
    suspend fun replaceMunicipalityCatalog(items: List<MunicipalityCatalogEntity>) {
        clearMunicipalityCatalog()
        if (items.isNotEmpty()) {
            upsertMunicipalityCatalog(items)
        }
    }

    // --- Municipality Packs Cache ---
    @Query("SELECT * FROM municipality_packs_cache WHERE municipalityId = :municipalityId LIMIT 1")
    suspend fun getCachedMunicipalityPack(municipalityId: String): MunicipalityPackCacheEntity?

    @Query("SELECT municipalityId FROM municipality_packs_cache")
    fun observeCachedPackIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMunicipalityPackCache(pack: MunicipalityPackCacheEntity)

    // --- Municipality Subscriptions ---
    @Query("SELECT * FROM municipality_subscriptions ORDER BY installedAtEpochMillis DESC")
    fun observeMunicipalitySubscriptions(): Flow<List<MunicipalitySubscriptionEntity>>

    @Query("SELECT * FROM municipality_subscriptions")
    suspend fun getMunicipalitySubscriptionsOnce(): List<MunicipalitySubscriptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMunicipalitySubscription(subscription: MunicipalitySubscriptionEntity)

    @Query("UPDATE municipality_subscriptions SET lastCheckedEpochMillis = :checkedAtMillis")
    suspend fun updateAllSubscriptionsLastChecked(checkedAtMillis: Long)

    @Query("DELETE FROM municipality_subscriptions")
    suspend fun deleteAllMunicipalitySubscriptions()

    // --- National Official Source Catalog Cache (manifest + 01..47 shards) ---
    @Query("SELECT * FROM source_catalog_shards_cache WHERE docId = :docId LIMIT 1")
    suspend fun getSourceCatalogShard(docId: String): SourceCatalogShardCacheEntity?

    @Query("SELECT docId FROM source_catalog_shards_cache")
    fun observeCachedSourceCatalogDocIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSourceCatalogShard(shard: SourceCatalogShardCacheEntity)
}

