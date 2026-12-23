package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BuildStatus {
    IDLE,
    EXTRACTING,
    PUSHING,
    SETTING_SECRETS,
    ADDING_WORKFLOW,
    BUILDING,
    COLLECTING_ARTIFACTS,
    SUCCESS,
    FAILED,
    CANCELLED
}

enum class BuildTarget(
    val workflowValue: String,
    val labelBn: String,
    val subtitleBn: String,
    val shortLabel: String
) {
    DEBUG_APK("debug_apk", "Debug APK", "Debug build for device testing", "Debug"),
    RELEASE_APK("release_apk", "Release APK", "Signed release APK file", "Release"),
    RELEASE_AAB("release_aab", "AAB (Play Store)", "Play Store app bundle", "AAB");

    companion object {
        fun fromStored(value: String?): BuildTarget =
            entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) ||
                    it.workflowValue.equals(value, ignoreCase = true)
            } ?: DEBUG_APK
    }
}

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val repoOwner: String,
    val repoName: String,
    val repoFullName: String,
    val isPrivate: Boolean,
    val defaultBranch: String = "main",
    val lastStatus: String = BuildStatus.IDLE.name,
    val lastRunId: Long? = null,
    val lastBuildId: Long? = null,
    val lastCommitSha: String? = null,
    val keystoreGenerated: Boolean = false,
    val keystoreAlias: String = "mohasin_release",
    val lastVersionName: String = "1.0.0",
    val lastVersionCode: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "builds",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class BuildEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val runId: Long? = null,
    val commitSha: String? = null,
    val status: String = BuildStatus.IDLE.name,
    val buildTarget: String = BuildTarget.DEBUG_APK.name,
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val stepIndex: Int = 0,
    val stepMessage: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val logText: String = "",
    val htmlUrl: String = "",
    val debugApkArtifactId: Long? = null,
    val debugApkSize: Long = 0L,
    val releaseApkArtifactId: Long? = null,
    val releaseApkSize: Long = 0L,
    val releaseAabArtifactId: Long? = null,
    val releaseAabSize: Long = 0L
)
