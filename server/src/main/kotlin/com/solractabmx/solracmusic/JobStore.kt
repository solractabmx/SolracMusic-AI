package com.solractabmx.solracmusic

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class JobStore {
    private val jobs = ConcurrentHashMap<String, MusicJob>()
    private val mutex = Mutex()

    suspend fun create(job: MusicJob): MusicJob = mutex.withLock {
        jobs[job.id] = job
        job
    }

    suspend fun get(id: String): MusicJob? = mutex.withLock { jobs[id] }

    suspend fun update(id: String, block: (MusicJob) -> Unit): MusicJob? = mutex.withLock {
        jobs[id]?.also(block)
    }

    suspend fun recent(limit: Int): List<MusicJob> = mutex.withLock {
        jobs.values.sortedByDescending { it.createdAt }.take(limit)
    }
}
