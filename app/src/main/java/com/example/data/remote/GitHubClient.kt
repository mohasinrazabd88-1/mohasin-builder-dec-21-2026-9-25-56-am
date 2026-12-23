package com.example.data.remote

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.core.ExtractedProjectFile
import com.example.core.SodiumSealedBox
import com.example.core.WorkflowTemplates
import com.example.data.local.SecurePreferences
import com.example.data.local.StoredKeystore
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class PushResult(
    val commitSha: String,
    val branch: String
)

class GitHubClient(private val securePrefs: SecurePreferences) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val token = securePrefs.getGithubToken()
            val reqBuilder = chain.request().newBuilder()
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "MohasinBuilder-Android/1.0")
            if (token.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }
            chain.proceed(reqBuilder.build())
        }
        .build()

    // Separate client without Authorization header for pre-signed S3/Azure redirect URLs
    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val api: GitHubApiService = Retrofit.Builder()
        .baseUrl("https://api.github.com/")
        .client(okHttp)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GitHubApiService::class.java)

    suspend fun verifyToken(): Result<GitHubUser> = withContext(Dispatchers.IO) {
        callSafely { api.getCurrentUser() }
    }

    suspend fun listRepos(): Result<List<GitHubRepo>> = withContext(Dispatchers.IO) {
        callSafely { api.listRepos() }
    }

    suspend fun createRepo(name: String, isPrivate: Boolean, description: String): Result<GitHubRepo> =
        withContext(Dispatchers.IO) {
            callSafely {
                api.createRepo(
                    CreateRepoRequest(
                        name = name,
                        description = description,
                        isPrivate = isPrivate,
                        autoInit = false
                    )
                )
            }
        }

    /**
     * Pushes all extracted project files atomically via Git Data API.
     * Automatically resolves the real default branch, initializes empty repositories,
     * deduplicates tree entries, and retries transient GitHub API/rate-limit errors.
     */
    suspend fun pushProjectFiles(
        owner: String,
        repo: String,
        branch: String,
        files: List<ExtractedProjectFile>,
        commitMessage: String,
        onProgress: (pushed: Int, total: Int, currentFile: String) -> Unit
    ): Result<PushResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanedFiles = sanitizeProjectFiles(files)
            if (cleanedFiles.isEmpty()) {
                throw IOException("No valid files found to push.")
            }

            // Fail fast with a clear message before uploading if any file is missing or too large
            for (projectFile in cleanedFiles) {
                if (!projectFile.file.exists() || !projectFile.file.isFile) {
                    throw IOException("File not found: ${projectFile.relativePath}. Please select the ZIP again.")
                }
                val size = projectFile.file.length()
                if (size > MAX_BLOB_BYTES) {
                    throw IOException(
                        "File is too large (${size / (1024 * 1024)} MB): ${projectFile.relativePath}. Maximum allowed is 50 MB."
                    )
                }
            }

            val (resolvedBranch, headSha) = resolveBranchAndHeadSha(owner, repo, branch)
            val encodedBranch = encodeRepoPath(resolvedBranch)

            // Upload blobs sequentially with retry/backoff to stay friendly to GitHub secondary rate limits
            val treeEntries = mutableListOf<GitTreeEntryInput>()
            val total = cleanedFiles.size
            cleanedFiles.forEachIndexed { idx, projectFile ->
                onProgress(idx + 1, total, projectFile.relativePath)
                val blobRes = uploadBlobWithRetry(owner, repo, projectFile.file.readBytes())
                val mode = if (projectFile.relativePath == "gradlew" ||
                    projectFile.relativePath.endsWith(".sh")
                ) {
                    "100755"
                } else {
                    "100644"
                }
                treeEntries.add(
                    GitTreeEntryInput(
                        path = projectFile.relativePath,
                        mode = mode,
                        type = "blob",
                        sha = blobRes.sha
                    )
                )
            }

            // Do NOT pass base_tree so stale files from old ZIPs are cleanly replaced
            val treeRes = executeWithRetry {
                api.createTree(
                    owner,
                    repo,
                    CreateTreeRequest(baseTree = null, tree = treeEntries)
                )
            }
            val commitRes = executeWithRetry {
                api.createCommit(
                    owner,
                    repo,
                    CreateCommitRequest(
                        message = commitMessage,
                        tree = treeRes.sha,
                        parents = listOf(headSha)
                    )
                )
            }
            updateOrCreateBranchRef(owner, repo, resolvedBranch, encodedBranch, commitRes.sha)
            PushResult(commitSha = commitRes.sha, branch = resolvedBranch)
        }
    }

    private suspend fun uploadBlobWithRetry(
        owner: String,
        repo: String,
        bytes: ByteArray
    ): CreateBlobResponse {
        val request = if (bytes.isEmpty()) {
            CreateBlobRequest(content = "", encoding = "utf-8")
        } else {
            CreateBlobRequest(
                content = Base64.encodeToString(bytes, Base64.NO_WRAP),
                encoding = "base64"
            )
        }
        return executeWithRetry { api.createBlob(owner, repo, request) }
    }

    private suspend fun updateOrCreateBranchRef(
        owner: String,
        repo: String,
        branch: String,
        encodedBranch: String,
        commitSha: String
    ) {
        val patchRes = api.updateRef(
            owner = owner,
            repo = repo,
            branch = encodedBranch,
            request = UpdateRefRequest(sha = commitSha, force = true)
        )
        if (patchRes.isSuccessful) return

        val patchCode = patchRes.code()
        val patchErr = patchRes.errorBody()?.string()
        if (patchCode == 404 || patchCode == 422) {
            val createRes = api.createRef(
                owner = owner,
                repo = repo,
                request = CreateRefRequest(ref = "refs/heads/$branch", sha = commitSha)
            )
            if (createRes.isSuccessful) return
            throw buildApiException(
                createRes.code(),
                createRes.errorBody()?.string() ?: patchErr
            )
        }
        throw buildApiException(patchCode, patchErr)
    }

    private suspend fun resolveBranchAndHeadSha(
        owner: String,
        repo: String,
        requestedBranch: String
    ): Pair<String, String> {
        val cleanRequested = requestedBranch.trim().ifBlank { "main" }
        var targetBranch = cleanRequested

        val initialRef = api.getRef(owner, repo, encodeRepoPath(targetBranch))
        if (initialRef.isSuccessful) {
            val sha = initialRef.body()?.refObject?.sha
                ?: throw IOException("Branch SHA not found.")
            return targetBranch to sha
        }

        val initialCode = initialRef.code()
        val initialErr = initialRef.errorBody()?.string()

        // On 404, verify the repository's actual default branch before assuming it is empty
        if (initialCode == 404) {
            val repoInfo = api.getRepo(owner, repo)
            if (repoInfo.isSuccessful) {
                val realDefault = repoInfo.body()?.defaultBranch?.trim().orEmpty()
                if (realDefault.isNotBlank() && realDefault != targetBranch) {
                    targetBranch = realDefault
                    val altRef = api.getRef(owner, repo, encodeRepoPath(targetBranch))
                    if (altRef.isSuccessful) {
                        val sha = altRef.body()?.refObject?.sha
                            ?: throw IOException("Branch SHA not found.")
                        return targetBranch to sha
                    }
                    if (altRef.code() != 404 && altRef.code() != 409) {
                        throw buildApiException(altRef.code(), altRef.errorBody()?.string())
                    }
                }
            }
        }

        if (initialCode == 404 || initialCode == 409) {
            // Empty / unborn repository: bootstrap with README.md via Contents API
            val readme = "# $repo\n\nManaged by Mohasin Builder.\n"
            val initB64 = Base64.encodeToString(readme.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val initRes = api.putContent(
                owner = owner,
                repo = repo,
                path = "README.md",
                request = PutContentRequest(
                    message = "Initial commit by Mohasin Builder",
                    content = initB64,
                    branch = targetBranch
                )
            )
            if (initRes.isSuccessful) {
                val commitSha = initRes.body()?.commit?.sha
                if (!commitSha.isNullOrBlank()) {
                    return targetBranch to commitSha
                }
            } else if (initRes.code() != 422 && initRes.code() != 409) {
                throw buildApiException(initRes.code(), initRes.errorBody()?.string())
            }

            // Wait briefly for GitHub to finalize the newly created ref
            repeat(4) {
                delay(1_000L)
                val retryRef = api.getRef(owner, repo, encodeRepoPath(targetBranch))
                if (retryRef.isSuccessful) {
                    val sha = retryRef.body()?.refObject?.sha
                    if (!sha.isNullOrBlank()) return targetBranch to sha
                }
            }
            throw buildApiException(initRes.code(), initRes.errorBody()?.string() ?: initialErr)
        }

        throw buildApiException(initialCode, initialErr)
    }

    suspend fun uploadKeystoreSecrets(
        owner: String,
        repo: String,
        keystore: StoredKeystore
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val publicKeyRes = unwrap(api.getActionsPublicKey(owner, repo))
            val recipientKey = Base64.decode(publicKeyRes.key, Base64.DEFAULT)

            val keystoreB64 = Base64.encodeToString(keystore.keystoreBytes, Base64.NO_WRAP)
            val secrets = mapOf(
                "KEYSTORE_BASE64" to keystoreB64,
                "KEYSTORE_PASSWORD" to keystore.storePassword,
                "KEY_ALIAS" to keystore.keyAlias,
                "KEY_PASSWORD" to keystore.keyPassword
            )

            for ((name, value) in secrets) {
                val sealed = SodiumSealedBox.seal(value.toByteArray(Charsets.UTF_8), recipientKey)
                val encryptedB64 = Base64.encodeToString(sealed, Base64.NO_WRAP)
                val res = api.putActionsSecret(
                    owner = owner,
                    repo = repo,
                    secretName = name,
                    request = PutSecretRequest(
                        encryptedValue = encryptedB64,
                        keyId = publicKeyRes.keyId
                    )
                )
                if (!res.isSuccessful) {
                    throw buildApiException(res.code(), res.errorBody()?.string())
                }
            }
        }
    }

    suspend fun putWorkflowFile(
        owner: String,
        repo: String,
        branch: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val yaml = WorkflowTemplates.generateBuildWorkflow()
            val encoded = Base64.encodeToString(yaml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val encodedPath = encodeRepoPath(WorkflowTemplates.WORKFLOW_PATH)
            var lastErr: IOException? = null
            repeat(3) { attempt ->
                val existingRes = api.getContent(owner, repo, encodedPath, branch)
                val existingSha = when {
                    existingRes.isSuccessful -> existingRes.body()?.sha
                    existingRes.code() == 404 -> null
                    else -> throw buildApiException(existingRes.code(), existingRes.errorBody()?.string())
                }

                val putRes = api.putContent(
                    owner = owner,
                    repo = repo,
                    path = encodedPath,
                    request = PutContentRequest(
                        message = "Add Mohasin Builder GitHub Actions workflow",
                        content = encoded,
                        branch = branch,
                        sha = existingSha
                    )
                )
                if (putRes.isSuccessful) {
                    return@runCatching putRes.body()?.commit?.sha.orEmpty()
                }
                val code = putRes.code()
                val errBody = putRes.errorBody()?.string()
                lastErr = buildApiException(code, errBody)
                if ((code == 404 || code == 409) && attempt < 2) {
                    delay(1_500L)
                } else {
                    throw lastErr
                }
            }
            throw lastErr ?: IOException("Could not add workflow file.")
        }
    }

    suspend fun dispatchBuildWorkflow(
        owner: String,
        repo: String,
        branch: String,
        target: com.example.data.local.BuildTarget = com.example.data.local.BuildTarget.DEBUG_APK
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            var lastError: IOException? = null
            var workflowUpdated = false
            repeat(6) { attempt ->
                val res = api.dispatchWorkflow(
                    owner = owner,
                    repo = repo,
                    workflowId = WorkflowTemplates.WORKFLOW_FILE_NAME,
                    request = WorkflowDispatchRequest(
                        ref = branch,
                        inputs = mapOf("build_target" to target.workflowValue)
                    )
                )
                if (res.isSuccessful) {
                    return@runCatching
                }
                val code = res.code()
                val errBody = res.errorBody()?.string()
                val apiError = buildApiException(code, errBody)
                lastError = apiError
                if (code == 422 &&
                    !workflowUpdated &&
                    errBody?.contains("input", ignoreCase = true) == true
                ) {
                    // Existing repository has an older workflow without build_target input; upgrade it
                    workflowUpdated = true
                    putWorkflowFile(owner, repo, branch).getOrThrow()
                    delay(2_500L)
                } else if (code == 404 && attempt < 5) {
                    delay(3_000L)
                } else {
                    throw apiError
                }
            }
            throw lastError ?: IOException("Could not start GitHub Actions workflow.")
        }
    }

    suspend fun listWorkflowRuns(owner: String, repo: String): Result<List<WorkflowRun>> =
        withContext(Dispatchers.IO) {
            callSafely { api.listWorkflowRuns(owner, repo, perPage = 10) }
                .map { it.workflowRuns }
        }

    suspend fun getWorkflowRun(owner: String, repo: String, runId: Long): Result<WorkflowRun> =
        withContext(Dispatchers.IO) {
            callSafely { api.getWorkflowRun(owner, repo, runId) }
        }

    suspend fun listWorkflowJobs(owner: String, repo: String, runId: Long): Result<List<WorkflowJob>> =
        withContext(Dispatchers.IO) {
            callSafely { api.listWorkflowJobs(owner, repo, runId) }
                .map { it.jobs }
        }

    suspend fun rerunWorkflow(owner: String, repo: String, runId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = api.rerunWorkflow(owner, repo, runId)
                if (!res.isSuccessful) {
                    throw buildApiException(res.code(), res.errorBody()?.string())
                }
            }
        }

    suspend fun cancelWorkflow(owner: String, repo: String, runId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = api.cancelWorkflow(owner, repo, runId)
                if (!res.isSuccessful) {
                    throw buildApiException(res.code(), res.errorBody()?.string())
                }
            }
        }

    suspend fun fetchRunFailureLogs(owner: String, repo: String, runId: Long): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jobs = unwrap(api.listWorkflowJobs(owner, repo, runId)).jobs
                val failedJob = jobs.firstOrNull { it.conclusion == "failure" }
                    ?: jobs.lastOrNull()
                    ?: return@runCatching "No build job logs found."

                val logUrl = "https://api.github.com/repos/$owner/$repo/actions/jobs/${failedJob.id}/logs"
                val noRedirectClient = okHttp.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val directOrRedirect = noRedirectClient.newCall(
                    Request.Builder().url(logUrl).build()
                ).execute().use { resp ->
                    when {
                        resp.code in 301..308 -> resp.header("Location")
                            ?: return@runCatching "Log download link unavailable."
                        resp.isSuccessful -> {
                            val inline = resp.body?.string().orEmpty()
                            return@runCatching formatLogTail(inline)
                        }
                        else -> return@runCatching "Failed to fetch logs (HTTP ${resp.code})."
                    }
                }
                downloadClient.newCall(
                    Request.Builder().url(directOrRedirect).build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@runCatching "Failed to fetch logs (HTTP ${resp.code})."
                    }
                    formatLogTail(resp.body?.string().orEmpty())
                }
            }
        }

    private fun formatLogTail(raw: String): String = when {
        raw.isBlank() -> "Log output is empty."
        raw.length > 24_000 -> "...(earlier output truncated)...\n" + raw.takeLast(24_000)
        else -> raw
    }

    suspend fun listArtifacts(owner: String, repo: String, runId: Long): Result<List<GitHubArtifact>> =
        withContext(Dispatchers.IO) {
            callSafely { api.listArtifacts(owner, repo, runId) }
                .map { it.artifacts.filter { a -> !a.expired } }
        }

    /**
     * Downloads a GitHub Actions artifact ZIP, extracts the inner APK/AAB file on the fly,
     * and streams it directly to the user's chosen SAF document Uri.
     */
    suspend fun downloadArtifactToUri(
        context: Context,
        owner: String,
        repo: String,
        artifactId: Long,
        targetUri: Uri,
        expectedExtension: String,
        expectedTotalBytes: Long = 0L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val token = securePrefs.getGithubToken()
            val url = "https://api.github.com/repos/$owner/$repo/actions/artifacts/$artifactId/zip"

            val noRedirectClient = okHttp.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            val initialReq = Request.Builder().url(url).build()
            val downloadUrl = noRedirectClient.newCall(initialReq).execute().use { resp ->
                if (resp.code in 301..308) {
                    resp.header("Location")
                        ?: throw IOException("Download link unavailable.")
                } else if (resp.isSuccessful) {
                    url
                } else {
                    throw buildApiException(resp.code, resp.body?.string())
                }
            }

            val finalReqBuilder = Request.Builder().url(downloadUrl)
            if (downloadUrl == url && token.isNotBlank()) {
                finalReqBuilder.header("Authorization", "Bearer $token")
            }

            downloadClient.newCall(finalReqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw buildApiException(resp.code, "Artifact download failed")
                }
                val body = resp.body ?: throw IOException("Empty download response.")
                val respContentLength = body.contentLength().coerceAtLeast(0L)
                val bodyStream = body.byteStream()
                val outStream = context.contentResolver.openOutputStream(targetUri)
                    ?: throw IOException("Could not save file.")

                var bytesWritten = 0L
                var lastReported = 0L
                ZipInputStream(bodyStream.buffered()).use { zis ->
                    var matched = false
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory &&
                            entry.name.lowercase().endsWith(expectedExtension.lowercase())
                        ) {
                            val totalHint = when {
                                entry.size > 0L -> entry.size
                                expectedTotalBytes > 0L -> expectedTotalBytes
                                else -> respContentLength
                            }
                            onProgress(0L, totalHint)
                            outStream.use { fos ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val r = zis.read(buf)
                                    if (r <= 0) break
                                    fos.write(buf, 0, r)
                                    bytesWritten += r
                                    if (bytesWritten - lastReported >= 48 * 1024L) {
                                        lastReported = bytesWritten
                                        onProgress(bytesWritten, totalHint.coerceAtLeast(bytesWritten))
                                    }
                                }
                            }
                            onProgress(bytesWritten, if (totalHint > 0L) maxOf(totalHint, bytesWritten) else bytesWritten)
                            matched = true
                            break
                        }
                        zis.closeEntry()
                    }
                    if (!matched) {
                        outStream.close()
                        throw IOException("No $expectedExtension file found inside the artifact.")
                    }
                }
                bytesWritten
            }
        }
    }

    suspend fun getLatestRelease(owner: String, repo: String): Result<GitHubRelease> =
        withContext(Dispatchers.IO) {
            callSafely { api.getLatestRelease(owner, repo) }
        }

    /**
     * Downloads a GitHub Release APK asset to [targetFile] with live progress reporting.
     * Supports both public releases (browser_download_url) and private releases (API asset url + token).
     */
    suspend fun downloadReleaseAssetToFile(
        asset: GitHubReleaseAsset,
        targetFile: java.io.File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<java.io.File> = withContext(Dispatchers.IO) {
        runCatching {
            val token = securePrefs.getGithubToken()
            val useApiAsset = token.isNotBlank() && asset.url.isNotBlank()

            val downloadUrl = if (useApiAsset) {
                val noRedirectClient = okHttp.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val req = Request.Builder()
                    .url(asset.url)
                    .header("Accept", "application/octet-stream")
                    .build()
                noRedirectClient.newCall(req).execute().use { resp ->
                    when {
                        resp.code in 301..308 -> resp.header("Location")
                            ?: throw IOException("Download link unavailable.")
                        resp.isSuccessful -> asset.url
                        else -> throw buildApiException(resp.code, resp.body?.string())
                    }
                }
            } else {
                asset.browserDownloadUrl.ifBlank {
                    throw IOException("Release APK download link unavailable.")
                }
            }

            val reqBuilder = Request.Builder().url(downloadUrl)
            if (useApiAsset && downloadUrl == asset.url) {
                reqBuilder.header("Authorization", "Bearer $token")
                reqBuilder.header("Accept", "application/octet-stream")
            }

            targetFile.parentFile?.mkdirs()
            val tempFile = java.io.File(targetFile.parentFile, "${targetFile.name}.part")
            if (tempFile.exists()) tempFile.delete()

            downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw buildApiException(resp.code, "Release APK download failed")
                }
                val body = resp.body ?: throw IOException("Empty download response.")
                val totalBytes = if (body.contentLength() > 0L) body.contentLength() else asset.size
                var downloaded = 0L

                body.byteStream().buffered().use { input ->
                    java.io.FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var lastReport = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            output.write(buf, 0, r)
                            downloaded += r
                            if (downloaded - lastReport >= 64 * 1024 || downloaded == totalBytes) {
                                lastReport = downloaded
                                onProgress(downloaded, totalBytes)
                            }
                        }
                    }
                }
                if (downloaded == 0L) {
                    tempFile.delete()
                    throw IOException("Downloaded APK file is empty.")
                }
                onProgress(downloaded, totalBytes.coerceAtLeast(downloaded))
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                targetFile
            }
        }
    }

    suspend fun listRepoFiles(
        owner: String,
        repo: String,
        branch: String
    ): Result<List<GitTreeEntry>> = withContext(Dispatchers.IO) {
        callSafely { api.getTree(owner, repo, encodeRepoPath(branch), recursive = 1) }
            .map { res -> res.tree.filter { it.type == "blob" }.sortedBy { it.path } }
    }

    suspend fun getFileContent(
        owner: String,
        repo: String,
        path: String,
        branch: String
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = normalizeRepoPath(path)
            if (cleanPath.isBlank()) throw IOException("Enter a valid file path.")
            val encodedPath = encodeRepoPath(cleanPath)
            val file = unwrap(api.getContent(owner, repo, encodedPath, branch))
            val rawB64 = file.content.orEmpty().replace("\n", "").replace("\r", "")
            if (file.encoding == "none" || (file.size > 0L && rawB64.isBlank())) {
                throw IOException("File exceeds 1 MB and cannot be opened in the text editor. Upload a replacement file instead.")
            }
            val text = if (rawB64.isNotBlank()) {
                String(Base64.decode(rawB64, Base64.DEFAULT), Charsets.UTF_8)
            } else {
                ""
            }
            val sha = file.sha.orEmpty()
            Pair(text, sha)
        }
    }

    suspend fun commitSingleFile(
        owner: String,
        repo: String,
        branch: String,
        path: String,
        contentBytes: ByteArray,
        commitMessage: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = normalizeRepoPath(path)
            if (cleanPath.isBlank()) throw IOException("Enter a valid file path.")
            if (contentBytes.size.toLong() > MAX_BLOB_BYTES) {
                throw IOException(
                    "File is too large (${contentBytes.size / (1024 * 1024)} MB). Maximum allowed is 50 MB."
                )
            }

            // Files above ~900 KB bypass Contents API's 1 MB limit via Git Data API
            if (contentBytes.size > CONTENTS_API_SAFE_BYTES) {
                return@runCatching commitSingleFileViaGitData(
                    owner, repo, branch, cleanPath, contentBytes, commitMessage
                )
            }

            val encodedPath = encodeRepoPath(cleanPath)
            val existingRes = api.getContent(owner, repo, encodedPath, branch)
            val existingSha = when {
                existingRes.isSuccessful -> existingRes.body()?.sha
                existingRes.code() == 404 -> null
                existingRes.code() == 403 -> {
                    val err = existingRes.errorBody()?.string()
                    if (err?.contains("too_large", ignoreCase = true) == true) {
                        return@runCatching commitSingleFileViaGitData(
                            owner, repo, branch, cleanPath, contentBytes, commitMessage
                        )
                    }
                    throw buildApiException(existingRes.code(), err)
                }
                else -> throw buildApiException(existingRes.code(), existingRes.errorBody()?.string())
            }

            val encoded = Base64.encodeToString(contentBytes, Base64.NO_WRAP)
            val res = unwrap(
                api.putContent(
                    owner = owner,
                    repo = repo,
                    path = encodedPath,
                    request = PutContentRequest(
                        message = commitMessage,
                        content = encoded,
                        branch = branch,
                        sha = existingSha
                    )
                )
            )
            res.commit?.sha.orEmpty()
        }
    }

    private suspend fun commitSingleFileViaGitData(
        owner: String,
        repo: String,
        branch: String,
        cleanPath: String,
        contentBytes: ByteArray,
        commitMessage: String
    ): String {
        val (resolvedBranch, headSha) = resolveBranchAndHeadSha(owner, repo, branch)
        val encodedBranch = encodeRepoPath(resolvedBranch)
        val headCommit = executeWithRetry { api.getCommit(owner, repo, headSha) }
        val blobRes = uploadBlobWithRetry(owner, repo, contentBytes)
        val mode = if (cleanPath == "gradlew" || cleanPath.endsWith(".sh")) "100755" else "100644"
        val treeRes = executeWithRetry {
            api.createTree(
                owner,
                repo,
                CreateTreeRequest(
                    baseTree = headCommit.tree.sha,
                    tree = listOf(
                        GitTreeEntryInput(
                            path = cleanPath,
                            mode = mode,
                            type = "blob",
                            sha = blobRes.sha
                        )
                    )
                )
            )
        }
        val commitRes = executeWithRetry {
            api.createCommit(
                owner,
                repo,
                CreateCommitRequest(
                    message = commitMessage,
                    tree = treeRes.sha,
                    parents = listOf(headSha)
                )
            )
        }
        updateOrCreateBranchRef(owner, repo, resolvedBranch, encodedBranch, commitRes.sha)
        return commitRes.sha
    }

    /**
     * Commits multiple updated files atomically on top of the current branch HEAD tree.
     * Ideal for quick app edits (strings.xml + build.gradle.kts + launcher icon PNGs).
     */
    suspend fun commitMultipleFiles(
        owner: String,
        repo: String,
        branch: String,
        files: Map<String, ByteArray>,
        commitMessage: String,
        onProgress: (done: Int, total: Int, path: String) -> Unit = { _, _, _ -> }
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = files.entries
                .mapNotNull { (rawPath, bytes) ->
                    val path = normalizeRepoPath(rawPath)
                    if (path.isBlank() || path.startsWith("../") || path.contains("/../")) null
                    else path to bytes
                }
                .distinctBy { it.first }

            if (cleaned.isEmpty()) {
                throw IOException("No changes found to commit.")
            }

            val (resolvedBranch, headSha) = resolveBranchAndHeadSha(owner, repo, branch)
            val encodedBranch = encodeRepoPath(resolvedBranch)
            val headCommit = executeWithRetry { api.getCommit(owner, repo, headSha) }

            val treeEntries = mutableListOf<GitTreeEntryInput>()
            cleaned.forEachIndexed { idx, (path, bytes) ->
                onProgress(idx + 1, cleaned.size, path)
                if (bytes.size.toLong() > MAX_BLOB_BYTES) {
                    throw IOException("File is too large: $path")
                }
                val blobRes = uploadBlobWithRetry(owner, repo, bytes)
                val mode = if (path == "gradlew" || path.endsWith(".sh")) "100755" else "100644"
                treeEntries.add(
                    GitTreeEntryInput(
                        path = path,
                        mode = mode,
                        type = "blob",
                        sha = blobRes.sha
                    )
                )
            }

            val treeRes = executeWithRetry {
                api.createTree(
                    owner,
                    repo,
                    CreateTreeRequest(
                        baseTree = headCommit.tree.sha,
                        tree = treeEntries
                    )
                )
            }
            val commitRes = executeWithRetry {
                api.createCommit(
                    owner,
                    repo,
                    CreateCommitRequest(
                        message = commitMessage,
                        tree = treeRes.sha,
                        parents = listOf(headSha)
                    )
                )
            }
            updateOrCreateBranchRef(owner, repo, resolvedBranch, encodedBranch, commitRes.sha)
            commitRes.sha
        }
    }

    private suspend fun <T> executeWithRetry(
        maxAttempts: Int = 4,
        block: suspend () -> Response<T>
    ): T {
        var lastException: Exception? = null
        for (attempt in 0 until maxAttempts) {
            try {
                val res = block()
                if (res.isSuccessful) {
                    return res.body() ?: throw IOException("Empty response from GitHub.")
                }
                val code = res.code()
                val errBody = res.errorBody()?.string()
                val retryAfterSec = res.headers()["Retry-After"]?.toLongOrNull()
                val isRateLimit = code == 429 || (code == 403 && (
                    errBody?.contains("rate limit", ignoreCase = true) == true ||
                        errBody?.contains("secondary rate", ignoreCase = true) == true
                    ))
                val isServerError = code in 500..504
                val apiEx = buildApiException(code, errBody)
                lastException = apiEx
                if ((isRateLimit || isServerError) && attempt < maxAttempts - 1) {
                    val waitMs = if (retryAfterSec != null && retryAfterSec in 1..15) {
                        retryAfterSec * 1000L
                    } else {
                        1_000L * (1L shl attempt)
                    }
                    delay(waitMs)
                } else {
                    throw apiEx
                }
            } catch (io: IOException) {
                if (attempt >= maxAttempts - 1) throw io
                // Do not retry non-transient HTTP API exceptions already thrown above
                if (io === lastException) throw io
                lastException = io
                delay(1_000L * (1L shl attempt))
            }
        }
        throw lastException ?: IOException("GitHub request failed.")
    }

    private suspend fun <T> callSafely(block: suspend () -> Response<T>): Result<T> =
        runCatching { unwrap(block()) }

    private fun <T> unwrap(response: Response<T>): T {
        if (response.isSuccessful) {
            return response.body() ?: throw IOException("Empty response from GitHub.")
        }
        throw buildApiException(response.code(), response.errorBody()?.string())
    }

    private fun buildApiException(code: Int, rawError: String?): IOException =
        IOException(formatApiErrorMessage(code, rawError))

    companion object {
        private const val MAX_BLOB_BYTES = 50L * 1024L * 1024L
        private const val CONTENTS_API_SAFE_BYTES = 900_000

        internal fun normalizeRepoPath(path: String): String =
            path.replace('\\', '/').trim().trimStart('/').replace(Regex("/+"), "/")

        internal fun encodeRepoPath(path: String): String =
            normalizeRepoPath(path).split('/').filter { it.isNotBlank() }.joinToString("/") { segment ->
                java.net.URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
            }

        /**
         * Normalizes paths, removes duplicates, and drops entries that collide with a
         * parent directory path so GitHub's POST /git/trees never rejects the push with 422.
         */
        internal fun sanitizeProjectFiles(files: List<ExtractedProjectFile>): List<ExtractedProjectFile> {
            val normalized = files.mapNotNull { entry ->
                val clean = normalizeRepoPath(entry.relativePath)
                if (clean.isBlank() || clean.startsWith("../") || clean.contains("/../")) {
                    null
                } else {
                    entry.copy(relativePath = clean)
                }
            }.distinctBy { it.relativePath }

            val directoryPrefixes = HashSet<String>()
            for (entry in normalized) {
                var idx = entry.relativePath.indexOf('/')
                while (idx > 0) {
                    directoryPrefixes.add(entry.relativePath.substring(0, idx))
                    idx = entry.relativePath.indexOf('/', idx + 1)
                }
            }
            return normalized.filterNot { it.relativePath in directoryPrefixes }
        }

        internal fun formatApiErrorMessage(code: Int, rawError: String?): String {
            val parsedMessage = runCatching {
                if (rawError.isNullOrBlank()) return@runCatching ""
                val obj = JSONObject(rawError)
                val msg = obj.optString("message")
                val errArr = obj.optJSONArray("errors")
                val firstErr = if (errArr != null && errArr.length() > 0) {
                    val item = errArr.opt(0)
                    when (item) {
                        is JSONObject -> item.optString("message").ifBlank { item.optString("code") }
                        is String -> item
                        else -> ""
                    }
                } else {
                    ""
                }
                listOf(msg, firstErr).filter { it.isNotBlank() }.joinToString(" — ")
            }.getOrDefault(rawError.orEmpty())

            val lower = parsedMessage.lowercase()
            val hint = when {
                lower.contains("workflow") && (lower.contains("refusing") || code == 403 || code == 422) ->
                    "GitHub token is missing 'workflow' scope. Add a token with repo + workflow permissions in Settings."
                lower.contains("resource not accessible by personal access token") ->
                    "Enable Contents (Read & write) and Workflows (Read & write) permissions on your fine-grained token."
                code == 429 || lower.contains("secondary rate") || lower.contains("rate limit") ->
                    "GitHub API rate limit reached. Please try again in a few minutes."
                lower.contains("git repository is empty") ->
                    "Repository is empty and could not be initialized automatically."
                lower.contains("rule violation") || lower.contains("protected branch") ->
                    "Branch protection blocked pushing to this branch."
                lower.contains("too_large") ->
                    "File exceeds GitHub Contents API size limit (1 MB)."
                lower.contains("\"sha\" wasn't supplied") ->
                    "File already exists in the repository, but SHA was missing. Please retry."
                code == 401 -> "Invalid or expired GitHub token. Update it in Settings."
                code == 403 -> "Access denied (check repo & workflow scopes) or rate limit reached."
                code == 404 -> "Repository, branch, or file not found."
                code == 422 -> "Invalid request (check repo name, branch, or file path)."
                else -> "GitHub API error (HTTP $code)"
            }
            val detail = parsedMessage.take(180).takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
            return "$hint$detail"
        }
    }
}
