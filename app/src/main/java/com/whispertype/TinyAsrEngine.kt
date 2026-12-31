package com.whispertype

import org.json.JSONArray
import java.io.File

/** All native calls must be made on the same dedicated engine thread. */
internal class TinyAsrEngine : AutoCloseable {
    private var model = 0L
    private var modelKey = ""
    private var session = 0L
    private val committed = mutableListOf<String>()
    private var partial = emptyList<String>()

    fun preload(pack: File, vad: File) {
        check(session == 0L)
        check(pack.isFile && vad.isFile) { "Install TinyASR model and VAD first" }
        val key = listOf(pack.absolutePath, pack.length(), pack.lastModified(),
            vad.absolutePath, vad.length(), vad.lastModified()).joinToString(":")
        if (model != 0L && key == modelKey) return
        close()
        TinyAsr.loadLibrary()
        model = TinyAsr.nativeLoadPaths(pack.absolutePath, vad.absolutePath, 0)
        check(model != 0L) { "TinyASR model loading failed" }
        modelKey = key
    }

    fun begin() {
        check(model != 0L && session == 0L)
        committed.clear()
        partial = emptyList()
        session = TinyAsr.nativeSessionNew(model, "en", "en", 1)
        check(session != 0L) { "Cannot start TinyASR session" }
    }

    fun push(pcm: ShortArray, offset: Int, count: Int): String {
        check(session != 0L)
        require(offset >= 0 && count > 0 && offset <= pcm.size - count)
        val samples = FloatArray(count) { pcm[offset + it] / 32768f }
        consume(TinyAsr.nativeSessionPush(session, samples, count))
        return (committed + partial).joinToString(" ")
    }

    fun finish(): String {
        check(session != 0L)
        try {
            consume(TinyAsr.nativeSessionFinish(session))
            return (committed + partial).joinToString(" ")
        } finally { cancel() }
    }

    fun transcribe(pcm: ShortArray, count: Int): String {
        check(model != 0L && session == 0L)
        require(count in 1..pcm.size)
        val samples = FloatArray(count) { pcm[it] / 32768f }
        val file = TinyAsr.nativeFileNew(model, samples, count, "en", 4)
        check(file != 0L) { "Cannot start TinyASR final pass" }
        try {
            val result = mutableListOf<String>()
            while (true) {
                val json = TinyAsr.nativeFileNext(file) ?: break
                result.addAll(words(JSONArray(json)))
            }
            return result.joinToString(" ")
        } finally { TinyAsr.nativeFileFree(file) }
    }

    private fun words(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull {
            array.optJSONObject(it)?.optString("text")?.trim()?.takeIf { word -> word.isNotEmpty() }
        }
    }

    private fun consume(json: String?) {
        if (json.isNullOrBlank()) return
        val events = JSONArray(json)
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (event.optString("type")) {
                "commit" -> {
                    committed.addAll(words(event.optJSONArray("words")))
                    partial = emptyList()
                }
                "partial" -> partial = words(event.optJSONArray("open")) + words(event.optJSONArray("tail"))
            }
        }
    }

    fun cancel() {
        if (session != 0L) TinyAsr.nativeSessionFree(session)
        session = 0L
        committed.clear()
        partial = emptyList()
    }

    override fun close() {
        cancel()
        if (model != 0L) TinyAsr.nativeFree(model)
        model = 0L
        modelKey = ""
    }
}
