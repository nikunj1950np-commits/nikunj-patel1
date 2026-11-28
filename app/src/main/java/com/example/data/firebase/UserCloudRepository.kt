package com.example.data.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.domain.model.AppLanguage
import com.example.domain.model.DailyMarketReport
import com.example.domain.model.NewsImpactAnalysis
import com.example.domain.model.NewsSentiment
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class WatchlistStockDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val symbol: String = "",
    val displayName: String = "",
    val sector: String = "",
    val notes: String = "",
    val targetPrice: Double? = null,
    val stopLoss: Double? = null,
    val alertsEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedAiReportDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reportType: String = "NEWS_IMPACT",
    val title: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val dimension: String = "",
    val sentiment: String = "NEUTRAL",
    val confidenceScore: Long = 50L,
    val summary: String = "",
    val affectedSectors: List<String> = emptyList(),
    val affectedStocks: List<String> = emptyList(),
    val intradayGuidance: String = "",
    val swingGuidance: String = "",
    val language: String = "EN",
    val eventDate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserAlertPreferencesDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val language: String = "EN",
    val breakingAlertsEnabled: Boolean = true,
    val divergenceAlertsEnabled: Boolean = true,
    val trackedDimensions: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class UserCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    fun observeWatchlist(userId: String): Flow<List<WatchlistStockDoc>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/watchlist"
        emitAll(
            db.collection("users").document(userId).collection("watchlist")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        WatchlistStockDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSavedReports(userId: String): Flow<List<SavedAiReportDoc>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/saved_reports"
        emitAll(
            db.collection("users").document(userId).collection("saved_reports")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        SavedAiReportDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePreferences(userId: String): Flow<UserAlertPreferencesDoc?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "users/$userId/preferences/default"
        emitAll(
            db.collection("users").document(userId).collection("preferences").document("default")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            UserAlertPreferencesDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addToWatchlist(
        symbol: String,
        displayName: String,
        sector: String,
        notes: String = "",
        targetPrice: Double? = null,
        stopLoss: Double? = null,
        alertsEnabled: Boolean = true
    ): Result<Unit> {
        val docId = sanitizeDocId(symbol)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$docId"
        return try {
            val uid = requireUserId()
            val cleanSymbol = symbol.trim().take(32)
            val cleanName = displayName.trim().ifBlank { cleanSymbol }.take(120)
            val cleanSector = sector.trim().ifBlank { "NSE Equity" }.take(80)
            val cleanNotes = notes.trim().take(500)
            require(cleanSymbol.isNotEmpty()) { "Symbol cannot be blank" }

            val docRef = db.collection("users").document(uid)
                .collection("watchlist").document(docId)
            docPath = docRef.path

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "displayName" to cleanName,
                    "sector" to cleanSector,
                    "alertsEnabled" to alertsEnabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanNotes.isNotEmpty()) updateMap["notes"] = cleanNotes
                if (targetPrice != null && targetPrice >= 0.0) updateMap["targetPrice"] = targetPrice
                if (stopLoss != null && stopLoss >= 0.0) updateMap["stopLoss"] = stopLoss
                docRef.update(updateMap).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "symbol" to cleanSymbol,
                    "displayName" to cleanName,
                    "sector" to cleanSector,
                    "notes" to cleanNotes.ifEmpty { null },
                    "targetPrice" to targetPrice?.takeIf { it >= 0.0 },
                    "stopLoss" to stopLoss?.takeIf { it >= 0.0 },
                    "alertsEnabled" to alertsEnabled,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateWatchlistItem(
        stockId: String,
        notes: String,
        targetPrice: Double?,
        stopLoss: Double?,
        alertsEnabled: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$stockId"
        return try {
            val uid = requireUserId()
            require(stockId.isNotBlank()) { "Watchlist stockId cannot be blank" }
            val docRef = db.collection("users").document(uid)
                .collection("watchlist").document(stockId)
            docPath = docRef.path
            val updateMap = mutableMapOf<String, Any>(
                "notes" to notes.trim().take(500),
                "alertsEnabled" to alertsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (targetPrice != null && targetPrice >= 0.0) updateMap["targetPrice"] = targetPrice
            if (stopLoss != null && stopLoss >= 0.0) updateMap["stopLoss"] = stopLoss
            docRef.update(updateMap).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeFromWatchlist(stockId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$stockId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("watchlist").document(stockId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveNewsImpactReport(analysis: NewsImpactAnalysis): Result<Unit> {
        val docId = sanitizeDocId("news_${System.currentTimeMillis()}")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/saved_reports/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("saved_reports").document(docId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "reportType" to "NEWS_IMPACT",
                "title" to analysis.headline.trim().ifBlank { "Market Impact Analysis" }.take(240),
                "sourceName" to analysis.sourceName.trim().ifBlank { "Verified Feed" }.take(120),
                "sourceUrl" to analysis.sourceUrl.trim().take(600).ifEmpty { null },
                "dimension" to analysis.dimension.trim().ifBlank { "India-US Policy" }.take(100),
                "sentiment" to analysis.sentiment.name,
                "confidenceScore" to analysis.confidenceScore.coerceIn(0, 100),
                "summary" to analysis.impactSummary.trim().ifBlank { "No summary" }.take(4000),
                "affectedSectors" to analysis.affectedSectors.take(20),
                "affectedStocks" to analysis.affectedStocks.take(30),
                "intradayGuidance" to analysis.intradayGuidance.trim().ifBlank { "Monitor VWAP and breadth." }.take(2000),
                "swingGuidance" to analysis.swingGuidance.trim().ifBlank { "Track policy follow-through." }.take(2000),
                "language" to analysis.language.code,
                "eventDate" to analysis.eventDate.ifBlank { "2026-11-27" }.take(32),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveDailyBriefReport(report: DailyMarketReport): Result<Unit> {
        val docId = sanitizeDocId("daily_${report.reportDate}_${System.currentTimeMillis() % 10000}")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/saved_reports/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("saved_reports").document(docId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "reportType" to "DAILY_BRIEF",
                "title" to report.title.trim().ifBlank { "Daily AI Market Intelligence Report" }.take(240),
                "sourceName" to "India-US Watch AI Terminal",
                "dimension" to "Daily Macro & Breadth Synthesis",
                "sentiment" to report.overallSentiment.name,
                "confidenceScore" to report.confidenceScore.coerceIn(0, 100),
                "summary" to report.executiveSummary.trim().ifBlank { "Daily report" }.take(4000),
                "affectedSectors" to report.keyAffectedSectors.take(20),
                "affectedStocks" to report.keyWatchStocks.take(30),
                "intradayGuidance" to report.intradayPlaybook.trim().ifBlank { "Monitor opening breadth." }.take(2000),
                "swingGuidance" to report.swingPlaybook.trim().ifBlank { "Track RBI & Fed trajectory." }.take(2000),
                "language" to report.language.code,
                "eventDate" to report.reportDate.ifBlank { "2026-11-27" }.take(32),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedReport(reportId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/saved_reports/$reportId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("saved_reports").document(reportId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(
        language: AppLanguage,
        breakingAlertsEnabled: Boolean,
        divergenceAlertsEnabled: Boolean,
        trackedDimensions: List<String>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/preferences/default"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("preferences").document("default")
            docPath = docRef.path
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "language" to language.code,
                        "breakingAlertsEnabled" to breakingAlertsEnabled,
                        "divergenceAlertsEnabled" to divergenceAlertsEnabled,
                        "trackedDimensions" to trackedDimensions.take(20),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "language" to language.code,
                        "breakingAlertsEnabled" to breakingAlertsEnabled,
                        "divergenceAlertsEnabled" to divergenceAlertsEnabled,
                        "trackedDimensions" to trackedDimensions.take(20),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}

fun String.toSafeSentiment(): NewsSentiment =
    NewsSentiment.entries.firstOrNull { it.name == this.uppercase() } ?: NewsSentiment.NEUTRAL

fun String.toSafeLanguage(): AppLanguage =
    AppLanguage.entries.firstOrNull { it.code == this.uppercase() } ?: AppLanguage.EN
