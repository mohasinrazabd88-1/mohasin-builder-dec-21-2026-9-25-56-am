package com.example.core

import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory handoff for extracted ZIP validation results and pending workflow dispatches
 * between screens and BuildStatusViewModel without stuffing large data in nav args.
 */
object PendingBuildCache {
    private val pendingZips = ConcurrentHashMap<Long, ZipValidationResult>()
    private val pendingDispatches = ConcurrentHashMap<Long, Boolean>()

    fun put(buildId: Long, zip: ZipValidationResult) {
        pendingZips[buildId] = zip
    }

    fun consume(buildId: Long): ZipValidationResult? = pendingZips.remove(buildId)

    fun markNeedsDispatch(buildId: Long) {
        pendingDispatches[buildId] = true
    }

    fun consumeNeedsDispatch(buildId: Long): Boolean = pendingDispatches.remove(buildId) == true
}
