package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observeById(id: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getById(id: Long): ProjectEntity?

    @Query("SELECT * FROM projects WHERE repoFullName = :fullName LIMIT 1")
    suspend fun getByRepoFullName(fullName: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(project: ProjectEntity): Long

    @Update
    suspend fun update(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface BuildDao {
    @Query("SELECT * FROM builds WHERE projectId = :projectId ORDER BY startedAt DESC")
    fun observeForProject(projectId: Long): Flow<List<BuildEntity>>

    @Query("SELECT * FROM builds WHERE id = :id")
    fun observeById(id: Long): Flow<BuildEntity?>

    @Query("SELECT * FROM builds WHERE id = :id")
    suspend fun getById(id: Long): BuildEntity?

    @Query("SELECT * FROM builds WHERE projectId = :projectId ORDER BY startedAt DESC LIMIT 1")
    suspend fun getLatestForProject(projectId: Long): BuildEntity?

    @Query("SELECT * FROM builds ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<BuildEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(build: BuildEntity): Long

    @Update
    suspend fun update(build: BuildEntity)
}
