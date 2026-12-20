package com.ljt.news.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Pure incremental full-article translation orchestrator.
 *
 * No Android / DAO dependencies so it is fully unit-testable. The caller supplies:
 *  - [paragraphs]            ordered source paragraphs
 *  - [existing]              index->zh map already translated (resume state; empty to start fresh)
 *  - [translateChunk]        translates one chunk (sublist) -> ordered zh list (same size)
 *  - [onProgress]            called after each successful chunk with the MERGED index->zh map,
 *                            so the caller can persist incrementally (resume-safe)
 *
 * Behaviour:
 *  - already-translated indices ([existing]) are skipped
 *  - after every successful chunk [onProgress] persists the merged map -> a mid-run failure
 *    keeps all prior chunks; a later call with the same [existing] resumes from the gap
 *  - on a chunk failure, [onProgress] is fired once with what succeeded, then failure returns
 *  - [force]-style re-translation is achieved by the caller passing an empty [existing]
 */
suspend fun runIncrementalTranslation(
    paragraphs: List<String>,
    existing: Map<Int, String>,
    translateChunk: suspend (List<String>) -> List<String>,
    onProgress: suspend (Map<Int, String>) -> Unit,
    chunkSize: Int,
    chunkDelayMs: Long = 0,
): Result<List<String?>> {
    // V0.3.6: language-neutral marker — the UI maps failures through AiError string resources.
    if (paragraphs.isEmpty()) return Result.failure(Exception(AiRepository.ERR_BODY_TOO_SHORT))

    val merged = existing.toMutableMap()
    val pending = paragraphs.indices.filter { existing[it] == null }
    if (pending.isEmpty()) {
        // everything already translated (e.g. legacy full cache)
        return Result.success(paragraphs.indices.map { existing[it] })
    }

    pending.chunked(chunkSize).forEachIndexed { ci, idxChunk ->
        if (ci > 0 && chunkDelayMs > 0) delay(chunkDelayMs)
        val chunk = idxChunk.map { paragraphs[it] }
        val zh = try {
            translateChunk(chunk)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onProgress(merged.toMap()) // persist what we have so far, then fail
            return Result.failure(e)
        }
        idxChunk.forEachIndexed { k, globalIdx ->
            zh.getOrNull(k)?.takeIf { it.isNotBlank() }?.let { merged[globalIdx] = it }
        }
        onProgress(merged.toMap())
    }
    return Result.success(paragraphs.indices.map { merged[it] })
}
