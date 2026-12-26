package io.github.csfasih.safeboard.ime

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.UserManager
import android.util.Log
import io.github.csfasih.safeboard.data.Language
import io.github.csfasih.safeboard.data.PersonalDictionary
import io.github.csfasih.safeboard.engine.GlidePath
import io.github.csfasih.safeboard.engine.KeyGeometry
import io.github.csfasih.safeboard.engine.LanguagePack
import io.github.csfasih.safeboard.engine.Press
import io.github.csfasih.safeboard.engine.SuggestEngine
import io.github.csfasih.safeboard.engine.SuggestOptions
import io.github.csfasih.safeboard.engine.Suggestion
import io.github.csfasih.safeboard.engine.Suggestions
import io.github.csfasih.safeboard.engine.UserHistory
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs the suggestion engine on its own thread and owns what it has learned.
 *
 * Learned words are stored in one file in the app's private, credential encrypted storage. Before the
 * phone is unlocked for the first time the file is out of reach and the engine simply works without it.
 */
class EngineHost(private val context: Context) {
    interface Listener {
        fun onSuggestions(result: Suggestions)
        fun onPredictions(result: List<Suggestion>)
        fun onGlide(result: List<Suggestion>, final: Boolean)
    }

    private val thread = HandlerThread("suggestions", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val history = UserHistory()
    private val engine = SuggestEngine(history)
    private val packs = HashMap<String, LanguagePack>()
    private val request = AtomicInteger()
    @Volatile private var historyLoaded = false
    private var savedVersion = 0L

    @Volatile var listener: Listener? = null

    private val historyFile get() = File(context.filesDir, "learned_words.bin")

    private fun loadHistory() {
        if (historyLoaded || context.getSystemService(UserManager::class.java)?.isUserUnlocked == false) return
        historyLoaded = true
        val file = historyFile
        if (file.exists()) {
            try {
                FileInputStream(file).use(history::load)
            } catch (e: Exception) {
                Log.w(TAG, "Learned words could not be read, starting fresh", e)
                history.clear()
                file.renameTo(File(file.path + ".damaged"))
            }
        }
        savedVersion = history.version
        val personal = PersonalDictionary(context)
        engine.setPersonalDictionary(personal.words(), personal.shortcuts())
    }

    /** Called whenever the keyboard opens; loads learned words once the phone has been unlocked. */
    fun wake() { if (!historyLoaded) post(::loadHistory) }

    private val saver = Runnable { saveNow() }

    private fun saveNow() {
        if (!historyLoaded || history.version == savedVersion) return
        try {
            val temp = File(historyFile.path + ".tmp")
            temp.outputStream().use { history.save(it); it.fd.sync() }
            if (temp.renameTo(historyFile)) savedVersion = history.version
        } catch (e: Exception) {
            Log.w(TAG, "Learned words could not be saved", e)
        }
    }

    private fun scheduleSave(delay: Long) {
        worker.removeCallbacks(saver)
        worker.postDelayed(saver, delay)
    }

    fun flush() = worker.post(saver)

    private fun pack(language: Language): LanguagePack? = packs.getOrPut(language.tag) {
        try {
            LanguagePack.open(openAsset(language.packAsset))
        } catch (e: Exception) {
            Log.e(TAG, "No language pack for ${language.tag}", e)
            return null
        }
    }

    /** Maps the asset straight from the APK, or copies it if a repackaged APK has compressed it. */
    private fun openAsset(name: String): ByteBuffer = try {
        context.assets.openFd(name).use { fd ->
            FileInputStream(fd.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
        }
    } catch (e: FileNotFoundException) {
        val bytes = context.assets.open(name).use { it.readBytes() }
        ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); flip() }
    }

    /** Switches to [languages], the first being the one shown on the space bar. */
    fun setLanguages(languages: List<Language>) = post {
        loadHistory()
        engine.setLanguages(languages.mapNotNull(::pack))
        packs.keys.retainAll(languages.map { it.tag }.toSet())
    }

    fun setGeometry(geometry: KeyGeometry) = post { engine.geometry = geometry }

    fun reloadPersonalDictionary() = post {
        val personal = PersonalDictionary(context)
        engine.setPersonalDictionary(personal.words(), personal.shortcuts())
    }

    @Volatile private var options = SuggestOptions()
    fun setOptions(value: SuggestOptions) { options = value }

    private fun post(block: () -> Unit) {
        worker.post {
            try {
                block()
            } catch (e: Exception) {
                // A bug in the suggestion engine must never take the keyboard down.
                Log.e(TAG, "Suggestion engine failed", e)
            }
        }
    }

    /** Drops outstanding requests; their results would be stale. */
    fun cancel() { request.incrementAndGet() }

    fun suggest(textBefore: String, presses: List<Press>, word: String) {
        val id = request.incrementAndGet()
        post {
            if (id != request.get()) return@post
            val result = engine.suggest(engine.contextOf(textBefore), presses, word, options)
            main.post { if (id == request.get()) listener?.onSuggestions(result) }
        }
    }

    fun predict(textBefore: String) {
        val id = request.incrementAndGet()
        post {
            if (id != request.get()) return@post
            val result = engine.predict(engine.contextOf(textBefore), options)
            main.post { if (id == request.get()) listener?.onPredictions(result) }
        }
    }

    fun glide(textBefore: String, path: GlidePath, final: Boolean) {
        val id = request.incrementAndGet()
        post {
            if (!final && id != request.get()) return@post
            val result = engine.glide(engine.contextOf(textBefore), path, options)
            main.post { if (final || id == request.get()) listener?.onGlide(result, final) }
        }
    }

    /** Result for [word], waiting at most [TIMEOUT_MS] so that typing never feels stuck. */
    fun suggestNow(textBefore: String, presses: List<Press>, word: String): Suggestions? =
        ask { engine.suggest(engine.contextOf(textBefore), presses, word, options) }

    private fun <T> ask(timeout: Long = TIMEOUT_MS, question: Callable<T>): T? {
        val latch = CountDownLatch(1)
        var answer: T? = null
        worker.postAtFrontOfQueue {
            try {
                answer = question.call()
            } catch (e: Exception) {
                Log.e(TAG, "Suggestion engine failed", e)
            }
            latch.countDown()
        }
        return if (latch.await(timeout, TimeUnit.MILLISECONDS)) answer else null
    }

    fun learn(textBefore: String, word: String, weight: Float) = post {
        history.unblock(word)
        engine.learn(engine.contextOf(textBefore), word, weight)
        scheduleSave(SAVE_DELAY_MS)
    }

    fun unlearn(textBefore: String, word: String) = post { engine.unlearn(engine.contextOf(textBefore), word) }

    fun block(word: String, done: () -> Unit) = post {
        history.block(word)
        scheduleSave(500)
        main.post(done)
    }

    // ---- For the settings screens -------------------------------------------------------------------

    fun learnedWords(callback: (List<String>) -> Unit) = post {
        loadHistory()
        val list = history.frequentWords(1f, 2000).filter { !engine.isKnownToDictionaries(it) }
        main.post { callback(list) }
    }

    fun forget(word: String, done: () -> Unit) = post {
        history.forget(word)
        scheduleSave(500)
        main.post(done)
    }

    fun clearLearned(done: () -> Unit) = post {
        history.clear()
        saveNow()
        historyFile.delete()
        main.post(done)
    }

    /** The spell checker gets its own engine, so that it never changes what the keyboard is doing. */
    private val checker by lazy(LazyThreadSafetyMode.NONE) { SuggestEngine(history) }

    fun setCheckerLanguages(languages: List<Language>) = post {
        loadHistory()
        checker.setLanguages(languages.mapNotNull { packs[it.tag] ?: pack(it) })
    }

    /** Corrections for [word], or null if there is nothing wrong with it. */
    fun check(word: String): List<String>? = ask(1500) {
        if (checker.isKnown(word)) null else checker.suggest(checker.contextOf(""), word.map { Press(it) }, word, options).items.take(5).map { it.text }
    }

    private companion object {
        const val TAG = "SafeBoard"
        const val TIMEOUT_MS = 180L
        const val SAVE_DELAY_MS = 8000L
    }
}
