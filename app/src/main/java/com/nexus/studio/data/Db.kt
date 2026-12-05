package com.nexus.studio.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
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
    @ColumnInfo(defaultValue = "") val role: String = "",      // architect | ui | backend | custom
    @ColumnInfo(defaultValue = "1") val enabled: Boolean = true,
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

@Entity(tableName = "agent_tasks")
data class AgentTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long = 0,
    val agentId: Long = 0,
    val title: String,
    val description: String = "",
    val status: String = "pending", // pending|assigned|running|waiting|reviewing|completed|failed|cancelled
    val priority: Int = 2,          // 1 high, 2 normal, 3 low
    val dependsOn: String = "",     // comma-separated task ids that must complete first
    val branch: String = "",        // planned isolation branch name (metadata)
    val progress: Int = 0,          // 0-100
    val result: String = "",
    /** Slice 6: groups tasks spawned by one collaboration session. */
    @ColumnInfo(defaultValue = "0") val collaborationId: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long = 0,
    val completedAt: Long = 0,
)

/**
 * A persisted office command (Perintah). Survives process death: the pipeline
 * state machine is queued → meeting → planning → proposing → approved →
 * executing → done/failed, and init resumes anything unfinished.
 */
@Entity(tableName = "office_commands")
data class OfficeCommand(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val request: String,
    val projectId: Long = 0,
    val managerId: Long = 0,
    @ColumnInfo(defaultValue = "0") val skipMeeting: Boolean = false,
    val status: String = "queued",
    val transcript: String = "",
    /** JSON array of plan options: [{key,title,vision,stages:[{title,role,description}]}] */
    val optionsJson: String = "",
    val chosenIndex: Int = -1,
    /** JSON array of chosen stages with resolved taskIds. */
    val stagesJson: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Unified ecosystem event (NEXUS HQ spec Part 14). Every module — Office,
 * Observer, Timeline, Task Board, Activity Feed — reads this single source.
 * Never store credentials or secrets in metadata.
 */
@Entity(tableName = "agent_events", indices = [
    Index("createdAt"), Index("agentId"), Index("projectId"), Index("taskId"),
])
data class AgentEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val agentId: Long = 0,
    val projectId: Long = 0,
    val taskId: Long = 0,
    val commandId: Long = 0,
    /** TASK_CREATED|TASK_ASSIGNED|TASK_STARTED|TASK_PROGRESS|TASK_COMPLETED|
     *  TASK_FAILED|TASK_CANCELLED|TASK_WAITING|AGENT_MESSAGE|FILE_COMMITTED|
     *  BUILD_TRIGGERED|BUILD_COMPLETED|BUILD_FAILED|COMMAND_RECEIVED|
     *  MEETING_STARTED|PLAN_PROPOSED|PLAN_CHOSEN|AGENT_STATUS|SYSTEM */
    val eventType: String,
    val status: String = "",
    val description: String = "",
    /** arbitrary JSON context (file path, diff stats, run id, …) */
    val metadata: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * A real command execution requested through the NEXUS Execution Bridge
 * (Slice 3.5). Records are created only by explicit request (manual or
 * agent ===EXEC=== block) and always pass through AWAITING_APPROVAL before
 * running — nothing executes silently. stdout/stderr are stored bounded.
 */
@Entity(tableName = "agent_executions", indices = [
    Index("status"), Index("agentId"),
])
data class AgentExecution(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Bridge-side execution id (also used for mid-flight cancel). */
    val execId: String = "",
    val agentId: Long = 0,
    val projectId: Long = 0,
    val taskId: Long = 0,
    /** office_commands id when the request came from the Office pipeline. */
    val commandId: Long = 0,
    val command: String,
    val cwd: String = "",
    /** queued|awaiting_approval|running|completed|failed|cancelled|timeout|unsupported */
    val status: String = "awaiting_approval",
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = -1,
    val error: String = "",
    val requestedAt: Long = System.currentTimeMillis(),
    val approvedAt: Long = 0,
    val startedAt: Long = 0,
    val endedAt: Long = 0,
)

/**
 * Slice 6 - a collaboration session: one user request decomposed by the
 * supervisor into AgentTasks that share this id. Status is derived from
 * member tasks; the row itself only tracks lifecycle + ownership.
 */
@Entity(tableName = "collaborations", indices = [Index("projectId")])
data class Collaboration(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long = 0,
    /** Supervisor agent (Gemini when configured) that decomposed the work. */
    val supervisorId: Long = 0,
    val request: String,
    /** planning|running|paused|review|completed|failed|cancelled */
    val status: String = "planning",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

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
    @Query("UPDATE agents SET name=:name, baseUrl=:baseUrl, apiKey=:apiKey, model=:model, systemPrompt=:systemPrompt, role=:role, enabled=:enabled WHERE id=:id")
    suspend fun updateAgent(id: Long, name: String, baseUrl: String, apiKey: String, model: String, systemPrompt: String, role: String, enabled: Boolean)
    @Query("UPDATE agents SET enabled=:enabled WHERE id=:id") suspend fun setEnabled(id: Long, enabled: Boolean)
    @Query("DELETE FROM agents WHERE id=:id") suspend fun deleteAgent(id: Long)
    @Query("UPDATE agents SET status=:status WHERE id=:id") suspend fun setStatus(id: Long, status: String)
    @Query("SELECT * FROM agents ORDER BY createdAt DESC") fun agents(): Flow<List<AgentProfile>>

    @Insert suspend fun insertMessage(m: AgentMessage): Long
    @Query("SELECT * FROM agent_messages WHERE agentId=:agentId ORDER BY timestamp ASC") fun messages(agentId: Long): Flow<List<AgentMessage>>
    @Query("SELECT * FROM agent_messages ORDER BY timestamp DESC LIMIT 80") fun recentMessages(): Flow<List<AgentMessage>>
    @Query("DELETE FROM agent_messages WHERE agentId=:agentId") suspend fun clearMessages(agentId: Long)
}

@Dao
interface TaskDao {
    @Insert suspend fun insertTask(t: AgentTask): Long
    @Query("UPDATE agent_tasks SET status=:status, agentId=:agentId, progress=:progress, result=:result, startedAt=:startedAt, completedAt=:completedAt WHERE id=:id")
    suspend fun updateTask(id: Long, status: String, agentId: Long, progress: Int, result: String, startedAt: Long, completedAt: Long)
    @Query("UPDATE agent_tasks SET status=:status, progress=:progress WHERE id=:id")
    suspend fun updateProgress(id: Long, status: String, progress: Int)
    @Query("UPDATE agent_tasks SET dependsOn=:deps WHERE id=:id")
    suspend fun setDependsOn(id: Long, deps: String)
    @Query("DELETE FROM agent_tasks WHERE id=:id") suspend fun deleteTask(id: Long)
    @Query("DELETE FROM agent_tasks WHERE projectId=:projectId") suspend fun deleteForProject(projectId: Long)
    @Query("SELECT * FROM agent_tasks ORDER BY createdAt DESC") fun tasks(): Flow<List<AgentTask>>
    @Query("SELECT * FROM agent_tasks WHERE projectId=:projectId ORDER BY createdAt DESC") fun tasksFor(projectId: Long): Flow<List<AgentTask>>
    @Query("SELECT * FROM agent_tasks WHERE status IN ('pending','assigned','waiting')") suspend fun openTasks(): List<AgentTask>
    @Query("SELECT * FROM agent_tasks WHERE status='running'") suspend fun runningTasks(): List<AgentTask>
    @Query("SELECT * FROM agent_tasks WHERE id=:id") suspend fun byId(id: Long): AgentTask?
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
interface CommandDao {
    @Insert suspend fun insertCommand(c: OfficeCommand): Long
    @Query("UPDATE office_commands SET status=:status, transcript=:transcript, optionsJson=:optionsJson, chosenIndex=:chosenIndex, stagesJson=:stagesJson, updatedAt=:updatedAt WHERE id=:id")
    suspend fun updateCommand(id: Long, status: String, transcript: String, optionsJson: String, chosenIndex: Int, stagesJson: String, updatedAt: Long)
    @Query("SELECT * FROM office_commands ORDER BY createdAt DESC") fun commands(): Flow<List<OfficeCommand>>
    @Query("SELECT * FROM office_commands WHERE id=:id") suspend fun byId(id: Long): OfficeCommand?
    @Query("SELECT * FROM office_commands WHERE status IN ('queued','meeting','planning','approved') ORDER BY createdAt ASC")
    suspend fun resumable(): List<OfficeCommand>
    @Query("DELETE FROM office_commands WHERE id=:id") suspend fun deleteCommand(id: Long)
}

@Dao
interface EventDao {
    @Insert suspend fun insertEvent(e: AgentEvent): Long
    @Query("SELECT * FROM agent_events ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun recentEvents(limit: Int = 300): Flow<List<AgentEvent>>
    @Query("SELECT * FROM agent_events WHERE agentId=:agentId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun eventsForAgent(agentId: Long, limit: Int = 200): Flow<List<AgentEvent>>
    @Query("SELECT * FROM agent_events WHERE projectId=:projectId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun eventsForProject(projectId: Long, limit: Int = 300): Flow<List<AgentEvent>>
    @Query("SELECT * FROM agent_events WHERE taskId=:taskId ORDER BY createdAt ASC, id ASC")
    fun eventsForTask(taskId: Long): Flow<List<AgentEvent>>
    @Query("SELECT * FROM agent_events WHERE eventType=:type ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun eventsOfType(type: String, limit: Int = 200): Flow<List<AgentEvent>>
    @Query("SELECT * FROM agent_events WHERE createdAt >= :since ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun eventsSince(since: Long, limit: Int = 300): Flow<List<AgentEvent>>
    /** Pagination for the Observer activity feed — rows older than [beforeId]. */
    @Query("SELECT * FROM agent_events WHERE id < :beforeId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun eventsBeforeId(beforeId: Long, limit: Int = 200): List<AgentEvent>
    @Query("DELETE FROM agent_events WHERE id IN (SELECT id FROM agent_events ORDER BY createdAt DESC, id DESC LIMIT -1 OFFSET :keep)")
    suspend fun prune(keep: Int = 5000)
}

@Dao
interface ExecutionDao {
    @Insert suspend fun insertExecution(e: AgentExecution): Long
    @Query("UPDATE agent_executions SET status=:status, stdout=:stdout, stderr=:stderr, exitCode=:exitCode, error=:error, approvedAt=:approvedAt, startedAt=:startedAt, endedAt=:endedAt WHERE id=:id")
    suspend fun updateExecution(id: Long, status: String, stdout: String, stderr: String,
                                exitCode: Int, error: String, approvedAt: Long,
                                startedAt: Long, endedAt: Long)
    @Query("SELECT * FROM agent_executions ORDER BY requestedAt DESC, id DESC LIMIT :limit")
    fun executions(limit: Int = 100): Flow<List<AgentExecution>>
    @Query("SELECT * FROM agent_executions WHERE status='awaiting_approval' ORDER BY requestedAt ASC")
    suspend fun awaitingApproval(): List<AgentExecution>
    @Query("SELECT * FROM agent_executions WHERE id=:id") suspend fun byId(id: Long): AgentExecution?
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

@Dao
interface CollaborationDao {
    @Insert suspend fun insertCollaboration(c: Collaboration): Long
    @Query("UPDATE collaborations SET status=:status, updatedAt=:updatedAt WHERE id=:id")
    suspend fun updateStatus(id: Long, status: String, updatedAt: Long)
    @Query("SELECT * FROM collaborations ORDER BY createdAt DESC")
    fun collaborations(): Flow<List<Collaboration>>
    @Query("SELECT * FROM collaborations WHERE id=:id") suspend fun byId(id: Long): Collaboration?
    @Query("SELECT * FROM collaborations WHERE projectId=:projectId ORDER BY createdAt DESC")
    fun forProject(projectId: Long): Flow<List<Collaboration>>
}

@Database(
    entities = [AgentProfile::class, AgentMessage::class, AgentTask::class, NexusProject::class, OfficeCommand::class, AgentEvent::class, BuildRecord::class, AgentExecution::class, Collaboration::class],
    version = 6,
    exportSchema = false
)
abstract class NexusDatabase : RoomDatabase() {
    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE agents ADD COLUMN role TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE agents ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("""CREATE TABLE IF NOT EXISTS agent_tasks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    projectId INTEGER NOT NULL, agentId INTEGER NOT NULL,
                    title TEXT NOT NULL, description TEXT NOT NULL,
                    status TEXT NOT NULL, priority INTEGER NOT NULL,
                    dependsOn TEXT NOT NULL, branch TEXT NOT NULL,
                    progress INTEGER NOT NULL, result TEXT NOT NULL,
                    createdAt INTEGER NOT NULL, startedAt INTEGER NOT NULL,
                    completedAt INTEGER NOT NULL)""")
            }
        }
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS office_commands (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    request TEXT NOT NULL, projectId INTEGER NOT NULL,
                    managerId INTEGER NOT NULL, skipMeeting INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL, transcript TEXT NOT NULL,
                    optionsJson TEXT NOT NULL, chosenIndex INTEGER NOT NULL,
                    stagesJson TEXT NOT NULL,
                    createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
            }
        }
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS agent_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    agentId INTEGER NOT NULL,
                    projectId INTEGER NOT NULL,
                    taskId INTEGER NOT NULL,
                    commandId INTEGER NOT NULL,
                    eventType TEXT NOT NULL,
                    status TEXT NOT NULL,
                    description TEXT NOT NULL,
                    metadata TEXT NOT NULL,
                    createdAt INTEGER NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_events_createdAt ON agent_events(createdAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_events_agentId ON agent_events(agentId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_events_projectId ON agent_events(projectId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_events_taskId ON agent_events(taskId)")
            }
        }
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS collaborations (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "projectId INTEGER NOT NULL, supervisorId INTEGER NOT NULL, " +
                    "request TEXT NOT NULL, status TEXT NOT NULL, " +
                    "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_collaborations_projectId ON collaborations(projectId)")
                db.execSQL("ALTER TABLE agent_tasks ADD COLUMN collaborationId INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS agent_executions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    execId TEXT NOT NULL,
                    agentId INTEGER NOT NULL,
                    projectId INTEGER NOT NULL,
                    taskId INTEGER NOT NULL,
                    commandId INTEGER NOT NULL,
                    command TEXT NOT NULL,
                    cwd TEXT NOT NULL,
                    status TEXT NOT NULL,
                    stdout TEXT NOT NULL,
                    stderr TEXT NOT NULL,
                    exitCode INTEGER NOT NULL,
                    error TEXT NOT NULL,
                    requestedAt INTEGER NOT NULL,
                    approvedAt INTEGER NOT NULL,
                    startedAt INTEGER NOT NULL,
                    endedAt INTEGER NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_executions_status ON agent_executions(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_agent_executions_agentId ON agent_executions(agentId)")
            }
        }
    }
    abstract fun agents(): AgentDao
    abstract fun tasks(): TaskDao
    abstract fun projects(): ProjectDao
    abstract fun commands(): CommandDao
    abstract fun events(): EventDao
    abstract fun executions(): ExecutionDao
    abstract fun builds(): BuildDao
    abstract fun collaborations(): CollaborationDao
}
