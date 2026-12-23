package com.example.data.local

import kotlinx.coroutines.flow.Flow

class ProjectRepository(
    private val projectDao: ProjectDao,
    private val buildDao: BuildDao
) {
    val allProjects: Flow<List<ProjectEntity>> = projectDao.observeAll()
    val allBuilds: Flow<List<BuildEntity>> = buildDao.observeAll()

    fun observeProject(id: Long): Flow<ProjectEntity?> = projectDao.observeById(id)

    fun observeBuildsForProject(projectId: Long): Flow<List<BuildEntity>> =
        buildDao.observeForProject(projectId)

    fun observeBuild(buildId: Long): Flow<BuildEntity?> = buildDao.observeById(buildId)

    suspend fun getProject(id: Long): ProjectEntity? = projectDao.getById(id)

    suspend fun getProjectByRepo(fullName: String): ProjectEntity? =
        projectDao.getByRepoFullName(fullName)

    suspend fun saveProject(project: ProjectEntity): Long = projectDao.insert(project)

    suspend fun updateProject(project: ProjectEntity) = projectDao.update(project)

    suspend fun deleteProject(id: Long) = projectDao.deleteById(id)

    suspend fun getBuild(id: Long): BuildEntity? = buildDao.getById(id)

    suspend fun getLatestBuild(projectId: Long): BuildEntity? =
        buildDao.getLatestForProject(projectId)

    suspend fun saveBuild(build: BuildEntity): Long = buildDao.insert(build)

    suspend fun updateBuild(build: BuildEntity) = buildDao.update(build)
}
