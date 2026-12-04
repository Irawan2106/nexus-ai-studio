package com.nexus.studio.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "agents")
data class AgentProfile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val model: String = "",
    val systemPrompt: String = "",
    val status: String = "idle", // idle | working | done | failed | cancelled
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "agent_messages")
data class AgentMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val agentId: Long,
    val role: String, // user | assistant | system
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "projects")
data class NexusProject(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val packageName: String,
    val language: String = "kotlin",   // kotlin | java
    val ui: String = "compose",        // compose | xml
    val minSdk: Int = 26,
    val repoOwner: String = "",
    val repoName: String = "",
    val repoUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val repoFullName: String
        get() = if (repoOwner.isBlank() || repoName.isBlank()) "" else "$repoOwner/$repoName"
}

@Entity(tableName = "builds")
data class BuildRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val runId: Long = 0,
    val runNumber: Int = 0,
    val status: String = "queued",     // queued | in_progress | completed
    val conclusion: String = "",       // success | failure | cancelled | ""
    val htmlUrl: String = "",
    val apkFileName: String = "",
    val apkPath: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface AgentDao {
    @Insert suspend fun insertAgent(a: AgentProfile): Long
    @Query("UPDATE agents SET name=:name, baseUrl=:baseUrl, apiKey=:apiKey, model=:model, systemPrompt=:systemPrompt WHERE id=:id")
    suspend fun updateAgent(id: Long, name: String, baseUrl: String, apiKey: String, model: String, systemPrompt: String)
    @Query("DELETE FROM agents WHERE id=:id") suspend fun deleteAgent(id: Long)
    @Query("UPDATE agents SET status=:status WHERE id=:id") suspend fun setStatus(id: Long, status: String)
    @Query("SELECT * FROM agents ORDER BY createdAt DESC") fun agents(): Flow<List<AgentProfile>>

    @Insert suspend fun insertMessage(m: AgentMessage): Long
    @Query("SELECT * FROM agent_messages WHERE agentId=:agentId ORDER BY timestamp ASC") fun messages(agentId: Long): Flow<List<AgentMessage>>
    @Query("DELETE FROM agent_messages WHERE agentId=:agentId") suspend fun clearMessages(agentId: Long)
}

@Dao
interface ProjectDao {
    @Insert suspend fun insertProject(p: NexusProject): Long
    @Query("UPDATE projects SET name=:name WHERE id=:id") suspend fun rename(id: Long, name: String)
    @Query("DELETE FROM projects WHERE id=:id") suspend fun delete(id: Long)
    @Query("SELECT * FROM projects ORDER BY createdAt DESC") fun projects(): Flow<List<NexusProject>>
    @Query("SELECT * FROM projects WHERE id=:id") suspend fun byId(id: Long): NexusProject?
}

@Dao
interface BuildDao {
    @Insert suspend fun insertBuild(b: BuildRecord): Long
    @Query("UPDATE builds SET runId=:runId, runNumber=:runNumber, status=:status, conclusion=:conclusion, htmlUrl=:htmlUrl, updatedAt=:updatedAt WHERE id=:id")
    suspend fun updateBuild(id: Long, runId: Long, runNumber: Int, status: String, conclusion: String, htmlUrl: String, updatedAt: Long)
    @Query("UPDATE builds SET apkFileName=:apk, apkPath=:path, updatedAt=:updatedAt WHERE id=:id")
    suspend fun setApk(id: Long, apk: String, path: String, updatedAt: Long)
    @Query("SELECT * FROM builds WHERE projectId=:projectId ORDER BY createdAt DESC") fun builds(projectId: Long): Flow<List<BuildRecord>>
    @Query("DELETE FROM builds WHERE projectId=:projectId") suspend fun deleteForProject(projectId: Long)
    @Query("SELECT * FROM builds ORDER BY createdAt DESC LIMIT 50") fun recent(): Flow<List<BuildRecord>>
    @Query("SELECT * FROM builds WHERE id=:id") suspend fun byId(id: Long): BuildRecord?
}

@Database(
    entities = [AgentProfile::class, AgentMessage::class, NexusProject::class, BuildRecord::class],
    version = 1, exportSchema = false
)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun agents(): AgentDao
    abstract fun projects(): ProjectDao
    abstract fun builds(): BuildDao
}
