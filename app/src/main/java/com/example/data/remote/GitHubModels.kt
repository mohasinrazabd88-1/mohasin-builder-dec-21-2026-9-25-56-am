package com.example.data.remote

import com.squareup.moshi.Json

data class GitHubUser(
    val login: String,
    val name: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null
)

data class GitHubOwner(
    val login: String
)

data class GitHubRepo(
    val id: Long,
    val name: String,
    @Json(name = "full_name") val fullName: String,
    val owner: GitHubOwner,
    @Json(name = "private") val isPrivate: Boolean,
    @Json(name = "default_branch") val defaultBranch: String = "main",
    val description: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "updated_at") val updatedAt: String? = null,
    val size: Long = 0L
)

data class CreateRepoRequest(
    val name: String,
    val description: String = "Built with Mohasin Builder",
    @Json(name = "private") val isPrivate: Boolean = true,
    @Json(name = "auto_init") val autoInit: Boolean = false
)

data class GitHubContentFile(
    val name: String? = null,
    val path: String? = null,
    val sha: String? = null,
    val size: Long = 0L,
    val content: String? = null,
    val encoding: String? = null
)

data class PutContentRequest(
    val message: String,
    val content: String, // Base64
    val branch: String? = null,
    val sha: String? = null
)

data class PutContentResponse(
    val content: GitHubContentFile? = null,
    val commit: GitHubCommitRef? = null
)

data class GitHubCommitRef(
    val sha: String? = null
)

data class GitRefObject(
    val sha: String,
    val type: String? = null
)

data class GitRefResponse(
    val ref: String,
    @Json(name = "object") val refObject: GitRefObject
)

data class GitCommitDetail(
    val sha: String,
    val tree: GitRefObject
)

data class CreateBlobRequest(
    val content: String, // Base64
    val encoding: String = "base64"
)

data class CreateBlobResponse(
    val sha: String
)

data class GitTreeEntryInput(
    val path: String,
    val mode: String = "100644",
    val type: String = "blob",
    val sha: String
)

data class CreateTreeRequest(
    @Json(name = "base_tree") val baseTree: String? = null,
    val tree: List<GitTreeEntryInput>
)

data class CreateTreeResponse(
    val sha: String
)

data class GitTreeEntry(
    val path: String,
    val mode: String,
    val type: String,
    val sha: String? = null,
    val size: Long? = null
)

data class GitTreeListResponse(
    val sha: String,
    val tree: List<GitTreeEntry> = emptyList(),
    val truncated: Boolean = false
)

data class CreateCommitRequest(
    val message: String,
    val tree: String,
    val parents: List<String>
)

data class CreateCommitResponse(
    val sha: String
)

data class UpdateRefRequest(
    val sha: String,
    val force: Boolean = true
)

data class CreateRefRequest(
    val ref: String,
    val sha: String
)

data class RepoPublicKeyResponse(
    @Json(name = "key_id") val keyId: String,
    val key: String // Base64 32-byte X25519 key
)

data class PutSecretRequest(
    @Json(name = "encrypted_value") val encryptedValue: String,
    @Json(name = "key_id") val keyId: String
)

data class WorkflowDispatchRequest(
    val ref: String,
    val inputs: Map<String, String>? = null
)

data class WorkflowRunsResponse(
    @Json(name = "total_count") val totalCount: Int = 0,
    @Json(name = "workflow_runs") val workflowRuns: List<WorkflowRun> = emptyList()
)

data class WorkflowRun(
    val id: Long,
    val name: String? = null,
    @Json(name = "head_sha") val headSha: String? = null,
    @Json(name = "head_branch") val headBranch: String? = null,
    val status: String = "", // queued, in_progress, completed
    val conclusion: String? = null, // success, failure, cancelled, skipped
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null
)

data class WorkflowJobsResponse(
    @Json(name = "total_count") val totalCount: Int = 0,
    val jobs: List<WorkflowJob> = emptyList()
)

data class WorkflowJob(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String? = null,
    val steps: List<WorkflowStep> = emptyList()
)

data class WorkflowStep(
    val name: String,
    val status: String,
    val conclusion: String? = null,
    val number: Int = 0
)

data class ArtifactsResponse(
    @Json(name = "total_count") val totalCount: Int = 0,
    val artifacts: List<GitHubArtifact> = emptyList()
)

data class GitHubArtifact(
    val id: Long,
    val name: String,
    @Json(name = "size_in_bytes") val sizeInBytes: Long = 0L,
    val expired: Boolean = false,
    @Json(name = "archive_download_url") val archiveDownloadUrl: String = ""
)

data class GitHubRelease(
    val id: Long,
    @Json(name = "tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @Json(name = "published_at") val publishedAt: String? = null,
    val assets: List<GitHubReleaseAsset> = emptyList()
)

data class GitHubReleaseAsset(
    val id: Long,
    val name: String,
    val size: Long = 0L,
    @Json(name = "content_type") val contentType: String? = null,
    val url: String = "",
    @Json(name = "browser_download_url") val browserDownloadUrl: String = ""
)
