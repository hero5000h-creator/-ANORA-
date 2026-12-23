package app.anora.quran

import ai.quranlab.tajweedformer.SharingSettingsView
import ai.quranlab.tajweedformer.TajweedChunk
import ai.quranlab.tajweedformer.TajweedClient
import ai.quranlab.tajweedformer.TajweedError
import ai.quranlab.tajweedformer.TajweedModel
import ai.quranlab.tajweedformer.TajweedSession
import ai.quranlab.tajweedformer.TajweedSessionOptions
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.util.Log
import android.widget.ScrollView
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * TRIAL: Quran Lab's TajweedFormer (a streaming model of the sounds of recitation, licence NPL-1.3) as the ears of
 * ANORA's own follow-along engine. The model is reached only through its SDK, which brings it to the phone and opens
 * it; nothing it hears is kept or sent by this code.
 */
class Lab : LabHook() {
    override fun service(): Class<out QasrService> = LabService::class.java
    override fun ready(ctx: Context) = state(ctx) == "ready"
    override fun percent() = percent
    override fun why() = why
    override fun state(ctx: Context) = when {
        failed -> "failed"
        getting -> "getting"
        prefs(ctx).getBoolean("got", false) -> "ready"
        else -> "none"
    }

    override fun fetch(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(Companion) {
            if (getting) return
            getting = true
            failed = false
            why = ""
            percent = 0
        }
        scope.launch {
            try {
                client(app).prefetch { done, total -> if (total > 0) percent = (done * 100 / total).toInt().coerceIn(0, 100) }
                prefs(app).edit().putBoolean("got", true).apply()
            } catch (e: Throwable) {
                fail("fetch", e)
            } finally {
                getting = false
            }
        }
    }

    override fun sharing(a: Activity) {
        scope.launch {
            try {
                val c = client(a.applicationContext)
                a.runOnUiThread {
                    if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                    val pad = (20 * a.resources.displayMetrics.density).toInt()
                    val box = ScrollView(a).apply { setPadding(pad, pad, pad, pad / 2); addView(SharingSettingsView(a, c)) }
                    AlertDialog.Builder(a).setView(box).setPositiveButton("إغلاق", null).show()
                }
            } catch (e: Throwable) {
                fail("sharing", e, false)
            }
        }
    }

    companion object {
        private const val TAG = "lab"
        internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var getting = false
        @Volatile private var failed = false
        @Volatile private var percent = 0
        @Volatile private var why = ""
        private var model: TajweedModel? = null

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("lab", Context.MODE_PRIVATE)

        /** One client for the process; the SDK may have made it already for its own work. */
        @Synchronized
        private fun client(app: Context): TajweedClient = TajweedClient.current ?: TajweedClient(app, BuildConfig.LAB_KEY)

        internal fun fail(where: String, e: Throwable, stop: Boolean = true) {
            why = where + ": " + if (e is TajweedError) e.code + (e.errorCause?.let { " " + it.stage + " " + it.reason } ?: "") else e.javaClass.simpleName + " " + e.message
            if (stop) failed = true
            Log.w(TAG, why, e)
        }

        /** The model, open (a second or so the first time). Not on the main thread. */
        internal fun open(ctx: Context): TajweedModel? = runBlocking {
            try {
                model ?: client(ctx.applicationContext).model().also { model = it }
            } catch (e: Throwable) {
                // (no answer from its server for now: tried again at the next start)
                fail("open", e, !(e is TajweedError && e.code == "needs_connection"))
                null
            }
        }

        internal fun close() {
            val m = model
            model = null
            scope.launch { try { m?.close() } catch (_: Throwable) {} }
        }

        internal fun lastWhy() = why
    }
}

/** QasrService with the trial's ears: the same microphone, messages and tape, in the app's own process. */
class LabService : QasrService() {
    private var model: TajweedModel? = null

    override fun ready(): String? {
        model = Lab.open(this)
        return if (model != null) null else Lab.lastWhy()
    }

    override fun engine(out: QuranListen.Out, old: Boolean, vowels: Boolean): Engine = LabEngine(model!!, out, vowels)

    override fun onDestroy() {
        super.onDestroy()
        Lab.close()
    }
}

/**
 * The microphone to the model, and what the model writes to the engine that walks the page's words (QuranTrack over
 * Sounds).
 */
private class LabEngine(private val model: TajweedModel, out: QuranListen.Out, vowels: Boolean) : QasrService.Engine {
    private val sounds = Sounds()
    private val track = QuranTrack(sounds, out)
    private val queue = LinkedBlockingQueue<FloatArray>()
    @Volatile private var on = true
    @Volatile private var failed: Throwable? = null
    private val worker: Thread

    init {
        val ctx = model.defaultContext
        if (model.tokens.count != TOKENS || model.tokens.wordBar != 1) throw IllegalStateException("tokens ${model.tokens.count}")
        // the limits that were measured for this very model, as it brings them: what is sure is marked, what is likely
        // stays a quiet note
        model.calibration?.let { c ->
            c.fusionWeight(ctx, "vowel_sub")?.let { sounds.lastLayer = it.toFloat() }
            c.threshold(ctx, "vowel_sub", "strict")?.let { sounds.sure = it.toFloat() }
            c.threshold(ctx, "vowel_sub", "balanced")?.let { sounds.doubt = minOf(it.toFloat(), sounds.sure) }
        }
        track.vowels = vowels
        track.async()
        worker = Thread({ listen(ctx) }, "anora-lab").apply { priority = Thread.MAX_PRIORITY - 1; start() }
    }

    override fun reset() = track.reset()
    override fun expect(words: Array<String>?, heard: Array<String>?, back: Boolean) = track.expect(words, heard, back)
    override fun warm(w: Int) { track.warm = w }

    override fun feed(x: FloatArray, n: Int) {
        failed?.let { throw Exception(it) }
        queue.add(x.copyOf(n))
        track.feed(x, n)
    }

    override fun close() {
        on = false
        track.close()
        // (the model has one take at a time: the next listener waits for this one to have ended)
        worker.join(3000)
    }

    /** One take after another: a take holds twenty minutes at most, so a long sitting is cut at a quiet moment. */
    private fun listen(ctx: String) = runBlocking {
        var at = 0L                                              // samples given to the model since the start
        try {
            while (on) {
                val from = at
                val s = session(ctx)
                val reader = Lab.scope.launch { read(s, from) }
                try {
                    while (on) {
                        val x = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                        s.push(x)
                        at += x.size
                        val long = at - from
                        if (long > CUT_AT && (long > CUT_BY || x.all { abs(it) < 0.004f })) break
                    }
                } finally {
                    end(s, reader)
                }
            }
        } catch (e: Throwable) {
            Lab.fail("listen", e)
            if (on) failed = e
        }
    }

    /** (the take of a listener that was just stopped may still be ending) */
    private suspend fun session(ctx: String): TajweedSession {
        var tries = 0
        while (true) {
            try {
                return model.session(TajweedSessionOptions(context = ctx, sampleRate = QuranAsr.RATE, heads = listOf(LAST, EARLIER)))
            } catch (e: TajweedError) {
                if (e.code != "session_open" || !on || ++tries > 25) throw e
                delay(200)
            }
        }
    }

    private suspend fun end(s: TajweedSession, reader: Job) {
        try { withTimeoutOrNull(2500) { s.finish(); reader.join() } ?: s.cancel() } catch (_: Throwable) { s.cancel() }
    }

    private suspend fun read(s: TajweedSession, from: Long) {
        try {
            s.chunks.collect { c -> take(c, from) }
        } catch (e: Throwable) {
            if (on) { Lab.fail("chunks", e); failed = e }
        }
    }

    private fun take(c: TajweedChunk, from: Long) {
        val a = c.heads[LAST] ?: return
        val b = c.heads[EARLIER]
        for (f in 0 until a.frames) {
            sounds.add(row(a.values, f), if (b != null && f < b.frames) row(b.values, f) else null, from + (c.firstFrame + f).toLong() * Sounds.FRAME)
        }
    }

    private fun row(v: FloatArray, f: Int): FloatArray {
        val r = FloatArray(Sounds.N)
        for (k in 0 until TOKENS) r[COLUMN[k]] = v[f * TOKENS + k].coerceIn(-30f, 0f)
        return r
    }

    private companion object {
        const val LAST = "log_probs"
        const val EARLIER = "inter1_log_probs"
        const val TOKENS = 38
        const val CUT_AT = 14L * 60 * QuranAsr.RATE
        const val CUT_BY = 19L * 60 * QuranAsr.RATE

        /** the model's tokens as the engine's sounds: nothing, the bar between words, 28 consonants, the nasal of
         *  ikhfa, a i u, long a i u, and a sound that is not of the Quran */
        val COLUMN = IntArray(TOKENS).also { c ->
            c[0] = Sounds.BLANK
            c[1] = Sounds.WORD
            "ءبتثجحخدذرزسشصضطظعغفقكلمنهوي".forEachIndexed { i, x -> c[2 + i] = QuranAsr.token(x) }
            intArrayOf(Sounds.NASAL, Sounds.A, Sounds.I, Sounds.U, Sounds.AA, Sounds.II, Sounds.UU, Sounds.OTHER).forEachIndexed { i, k -> c[30 + i] = k }
        }
    }
}
