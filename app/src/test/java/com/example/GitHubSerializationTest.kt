package com.example

import com.example.core.ExtractedProjectFile
import com.example.data.remote.CreateBlobRequest
import com.example.data.remote.CreateBlobResponse
import com.example.data.remote.CreateCommitRequest
import com.example.data.remote.CreateCommitResponse
import com.example.data.remote.CreateRefRequest
import com.example.data.remote.CreateRepoRequest
import com.example.data.remote.CreateTreeRequest
import com.example.data.remote.CreateTreeResponse
import com.example.data.remote.GitHubClient
import com.example.data.remote.GitHubContentFile
import com.example.data.remote.GitHubRepo
import com.example.data.remote.GitRefResponse
import com.example.data.remote.GitTreeEntryInput
import com.example.data.remote.PutContentRequest
import com.example.data.remote.PutContentResponse
import com.example.data.remote.UpdateRefRequest
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GitHubSerializationTest {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    @Test
    fun moshiSerializesAndDeserializesGitHubModels() {
        val putReq = PutContentRequest(
            message = "Initial commit",
            content = "SGVsbG8=",
            branch = "main",
            sha = null
        )
        val putJson = moshi.adapter(PutContentRequest::class.java).toJson(putReq)
        assertTrue(putJson.contains("\"branch\":\"main\""))
        assertTrue(!putJson.contains("\"sha\":"))

        val treeReq = CreateTreeRequest(
            baseTree = null,
            tree = listOf(GitTreeEntryInput(path = "app/build.gradle.kts", mode = "100644", type = "blob", sha = "abc"))
        )
        val treeJson = moshi.adapter(CreateTreeRequest::class.java).toJson(treeReq)
        assertTrue(!treeJson.contains("base_tree"))
        assertTrue(treeJson.contains("\"path\":\"app/build.gradle.kts\""))

        val refJson = """{"ref":"refs/heads/main","object":{"sha":"deadbeef","type":"commit"}}"""
        val ref = moshi.adapter(GitRefResponse::class.java).fromJson(refJson)
        assertNotNull(ref)
        assertEquals("deadbeef", ref?.refObject?.sha)

        val repoJson = """{"id":1,"name":"demo","full_name":"u/demo","owner":{"login":"u"},"private":true,"default_branch":"main","html_url":"https://github.com/u/demo"}"""
        val repo = moshi.adapter(GitHubRepo::class.java).fromJson(repoJson)
        assertEquals("u/demo", repo?.fullName)
        assertTrue(repo?.isPrivate == true)

        val blobReqJson = moshi.adapter(CreateBlobRequest::class.java).toJson(CreateBlobRequest(content = "YQ==", encoding = "base64"))
        assertTrue(blobReqJson.contains("\"encoding\":\"base64\""))
        assertEquals("b1", moshi.adapter(CreateBlobResponse::class.java).fromJson("""{"sha":"b1"}""")?.sha)
        assertEquals("t1", moshi.adapter(CreateTreeResponse::class.java).fromJson("""{"sha":"t1"}""")?.sha)

        val commitJson = moshi.adapter(CreateCommitRequest::class.java).toJson(CreateCommitRequest("msg", "t1", listOf("p1")))
        assertTrue(commitJson.contains("\"parents\":[\"p1\"]"))
        assertEquals("c1", moshi.adapter(CreateCommitResponse::class.java).fromJson("""{"sha":"c1"}""")?.sha)

        val updateRefJson = moshi.adapter(UpdateRefRequest::class.java).toJson(UpdateRefRequest("c1", true))
        assertTrue(updateRefJson.contains("\"force\":true"))

        val createRefJson = moshi.adapter(CreateRefRequest::class.java).toJson(CreateRefRequest("refs/heads/main", "c1"))
        assertTrue(createRefJson.contains("\"ref\":\"refs/heads/main\""))
        assertTrue(createRefJson.contains("\"sha\":\"c1\""))

        val createRepoJson = moshi.adapter(CreateRepoRequest::class.java).toJson(CreateRepoRequest("my-app", "desc", true, false))
        assertTrue(createRepoJson.contains("\"private\":true"))
        assertTrue(createRepoJson.contains("\"auto_init\":false"))

        val putResp = moshi.adapter(PutContentResponse::class.java).fromJson("""{"content":{"sha":"f1","path":"README.md"},"commit":{"sha":"c2"}}""")
        assertEquals("f1", putResp?.content?.sha)
        assertEquals("c2", putResp?.commit?.sha)

        val contentFile = moshi.adapter(GitHubContentFile::class.java).fromJson("""{"name":"a.kt","path":"a.kt","sha":"s1","size":5,"content":"aGVsbG8=","encoding":"base64"}""")
        assertEquals("s1", contentFile?.sha)
    }

    @Test
    fun pathNormalizationAndEncodingHandleSpecialCharacters() {
        assertEquals("app/src/main/My File.kt", GitHubClient.normalizeRepoPath("\\app//src\\main/My File.kt"))
        assertEquals("app/src/main/My%20File.kt", GitHubClient.encodeRepoPath("/app//src/main/My File.kt"))
        assertEquals(".github/workflows/mohasin-build.yml", GitHubClient.encodeRepoPath(".github/workflows/mohasin-build.yml"))
        assertEquals("feature/v1", GitHubClient.encodeRepoPath("feature/v1"))
    }

    @Test
    fun sanitizeProjectFilesDropsDuplicatesTraversalAndCollisions() {
        val dummy = File("dummy")
        val input = listOf(
            ExtractedProjectFile("app/build.gradle.kts", dummy, 10),
            ExtractedProjectFile("/app//build.gradle.kts", dummy, 10),
            ExtractedProjectFile("../evil.txt", dummy, 10),
            ExtractedProjectFile("app/res", dummy, 10),
            ExtractedProjectFile("app/res/values/strings.xml", dummy, 10)
        )
        val result = GitHubClient.sanitizeProjectFiles(input).map { it.relativePath }
        assertEquals(listOf("app/build.gradle.kts", "app/res/values/strings.xml"), result)
    }

    @Test
    fun formatApiErrorMessageProducesClearEnglishHints() {
        val workflowErr = GitHubClient.formatApiErrorMessage(
            403,
            """{"message":"refusing to allow a Personal Access Token to create or update workflow `.github/workflows/mohasin-build.yml` without `workflow` scope"}"""
        )
        assertTrue(workflowErr.contains("workflow"))

        val rateLimitErr = GitHubClient.formatApiErrorMessage(
            403,
            """{"message":"You have exceeded a secondary rate limit."}"""
        )
        assertTrue(rateLimitErr.contains("rate limit", ignoreCase = true))

        val emptyErr = GitHubClient.formatApiErrorMessage(
            409,
            """{"message":"Git Repository is empty."}"""
        )
        assertTrue(emptyErr.contains("empty", ignoreCase = true))

        val fineGrainedErr = GitHubClient.formatApiErrorMessage(
            403,
            """{"message":"Resource not accessible by personal access token"}"""
        )
        assertTrue(fineGrainedErr.contains("fine-grained", ignoreCase = true))
    }

    @Test
    fun buildTargetWorkflowDispatchAndTemplateMatch() {
        assertEquals("debug_apk", com.example.data.local.BuildTarget.DEBUG_APK.workflowValue)
        assertEquals("release_apk", com.example.data.local.BuildTarget.RELEASE_APK.workflowValue)
        assertEquals("release_aab", com.example.data.local.BuildTarget.RELEASE_AAB.workflowValue)
        assertEquals(
            com.example.data.local.BuildTarget.RELEASE_AAB,
            com.example.data.local.BuildTarget.fromStored("release_aab")
        )

        val dispatchReq = com.example.data.remote.WorkflowDispatchRequest(
            ref = "main",
            inputs = mapOf("build_target" to com.example.data.local.BuildTarget.RELEASE_AAB.workflowValue)
        )
        val dispatchJson = moshi.adapter(com.example.data.remote.WorkflowDispatchRequest::class.java).toJson(dispatchReq)
        assertTrue(dispatchJson.contains("\"build_target\":\"release_aab\""))

        val yaml = com.example.core.WorkflowTemplates.generateBuildWorkflow()
        assertTrue(yaml.contains("build_target:"))
        assertTrue(yaml.contains("debug_apk"))
        assertTrue(yaml.contains("release_apk"))
        assertTrue(yaml.contains("release_aab"))
        assertTrue(yaml.contains(":app:assembleDebug"))
        assertTrue(yaml.contains(":app:assembleRelease"))
        assertTrue(yaml.contains(":app:bundleRelease"))
    }
}
