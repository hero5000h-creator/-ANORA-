package app.anora.quran

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.Tilawa
import dev.tilawa.TilawaEvent
import dev.tilawa.TilawaOptions
import dev.tilawa.TilawaSession
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Tilawa v6 (MIT, github.com/yazinsai/tilawa) as a second judge of the harakat, in a process of its own (TilawaLink).
 * It hears the same audio as the follow-along and follows the passage the reader is in, from the ayah of the word due
 * on the page to 30 ayat on, with its own tracker; a vowel it confirms was said as another goes to the page as
 * "$ayah:word:~heard". Its models ship in the app (assets/tilawa-v6, from tools/tilawa.sh) and are put where the SDK
 * looks for them before it starts, so it never downloads anything, and its usage counts are off: nothing leaves
 * the phone. The same rules run in the follow-along replay (tests/follow/tilawa_judge.js): keep the two the same.
 */
class TilawaService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val work = Channel<Any>(Channel.UNLIMITED)
    /** audio waiting for the engine, in 100 ms pieces */
    private val behind = AtomicInteger(0)
    @Volatile private var reply: Messenger? = null

    private var tilawa: Tilawa? = null
    private var failed = false
    private var session: TilawaSession? = null
    private var surah = 0
    private var from = 0
    private var to = 0

    private class Open(val to: Messenger?)
    private class Place(val ayah: Int, val word: Int)
    private class Pcm(val x: FloatArray)
    private object Reset
    private object Close

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m ->
        when (m.what) {
            TilawaLink.OPEN -> work.trySend(Open(m.replyTo))
            TilawaLink.PLACE -> work.trySend(Place(m.arg1, m.arg2))
            TilawaLink.PCM -> {
                val b = m.data.getByteArray("x")
                if (b != null) {
                    val x = FloatArray(b.size / 2) { i -> ((b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)).toShort() / 32768f }
                    behind.incrementAndGet()
                    work.trySend(Pcm(x))
                }
            }
            TilawaLink.RESET -> work.trySend(Reset)
            TilawaLink.CLOSE -> work.trySend(Close)
            else -> return@Handler false
        }
        true
    })

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (c in work) {
                try {
                    take(c)
                } catch (e: Throwable) {
                    Log.w(TAG, "tilawa", e)
                    drop()
                }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = inbox.binder

    override fun onDestroy() {
        work.close()
        runBlocking {
            drop()
            try { tilawa?.dispose() } catch (_: Throwable) {}
        }
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun take(c: Any) {
        when (c) {
            is Open -> {
                reply = c.to
                say(TilawaLink.READY, if (load() != null) 1 else 0, null)
            }
            is Place -> place(c.ayah)
            is Pcm -> {
                val n = behind.decrementAndGet()
                val s = session ?: return
                // more than 4 s behind (a slow or hot phone): it rests until the reader starts again elsewhere
                if (n > 40) {
                    Log.w(TAG, "too slow on this phone")
                    drop()
                    say(TilawaLink.READY, 0, null)
                    return
                }
                for (e in s.pushAudio(c.x, RATE)) verdict(e)
            }
            Reset -> drop()
            Close -> {
                drop()
                reply = null
            }
        }
    }

    /** The engine, once: its files put where the SDK looks for them, then loaded (seconds, the first time). */
    private suspend fun load(): Tilawa? {
        tilawa?.let { return it }
        if (failed) return null
        return try {
            val dir = File(noBackupFilesDir, "tilawa")
            for ((asset, key, n) in FILES) copy("tilawa-v6/$asset", File(dir, key), n)
            Tilawa.create(this, TilawaOptions(tier = "lite", threads = 1, telemetry = false, assetBase = "https://tilawa.invalid/v6/")).also { tilawa = it }
        } catch (e: Throwable) {
            Log.w(TAG, "could not load", e)
            failed = true
            null
        }
    }

    /** (the SDK takes a file of the right size as its own; a store build may compress the assets, so the sizes are here) */
    private fun copy(asset: String, f: File, n: Long) {
        if (f.length() == n) return
        f.parentFile?.mkdirs()
        val part = File(f.path + ".part")
        assets.open(asset).use { i -> part.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        if (!part.renameTo(f)) throw IllegalStateException("could not store $asset")
    }

    /** The word due is in the ayah given (from 1 over the whole Quran): a new passage when it is outside the one followed. */
    private suspend fun place(ayah: Int) {
        val t = tilawa ?: return
        if (ayah < 1 || ayah > FIRST[114]) return
        var s = 1
        while (FIRST[s] < ayah) s++
        val a = ayah - FIRST[s - 1]
        if (session != null && s == surah && a in from..to) return
        drop()
        surah = s
        from = a
        to = minOf(a + AHEAD, AYAT[s - 1])
        session = t.startMemorization(
            Passage(s, from, to),
            SessionPolicy(confirm = SessionPolicy.Confirm.AfterNextWord, pronunciation = SessionPolicy.Pronunciation.Only(CLASSES)),
        )
    }

    private fun drop() {
        try { session?.dispose() } catch (_: Throwable) {}
        session = null
    }

    /** Only a vowel said as another (the same number of sounds): one heard missing or extra is mostly a stop on the word
     *  or the model's own slip (on the 96 test splices every catch was a swap). */
    private fun verdict(e: TilawaEvent) {
        if (e !is TilawaEvent.Checker || e.state != "confirmed" || e.errorClass !in CLASSES) return
        val ex = e.expected ?: return
        val ob = e.observed ?: return
        if (ob.length != ex.length) return
        val l = e.location
        if (l.surah !in 1..114) return
        val b = Bundle()
        b.putString("text", "$" + (FIRST[l.surah - 1] + l.ayah) + ":" + (l.word - 1) + ":~" + arabic(ob))
        say(TilawaLink.VERDICT, 0, b)
    }

    private fun say(what: Int, a: Int, d: Bundle?) {
        val r = reply ?: return
        val m = Message.obtain(null, what, a, 0)
        if (d != null) m.data = d
        try {
            r.send(m)
        } catch (_: RemoteException) {
            reply = null
        }
    }

    companion object {
        private const val TAG = "tilawa"
        private const val RATE = 16_000
        private const val AHEAD = 30
        private val CLASSES = listOf("short_vowel", "long_vowel", "vowel_length")

        /** the files the SDK would download, as they ship in the app's assets (tilawa-v6/...) and the SDK's cache keys */
        private val FILES = listOf(
            Triple("lite.onnx", "tilawa-v6-lite-int8@2/model.onnx", 25_730_001L),
            Triple("verifier.onnx", "tilawa-v6-verifier-int8@2/verifier.onnx", 13_692_713L),
            Triple("ref-v6-45.json", "reference/ref-v6-45.json", 2_274_422L),
        )

        private val AYAT = intArrayOf(
            7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111, 43, 52, 99, 128, 111, 110, 98, 135, 112, 78, 118, 64, 77,
            227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83, 182, 88, 75, 85, 54, 53, 89, 59, 37, 35, 38, 29, 18, 45, 60, 49, 62, 55,
            78, 96, 29, 22, 24, 13, 14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28, 20, 56, 40, 31, 50, 40, 46, 42, 29, 19, 36,
            25, 22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19, 5, 8, 8, 11, 11, 8, 3, 9, 5, 4, 7, 3, 6, 3, 5, 4, 5, 6,
        )
        /** FIRST[s]: the ayat before surah s + 1 (FIRST[0] = 0, FIRST[114] = 6236) */
        private val FIRST = IntArray(115).also { f -> for (s in 1..114) f[s] = f[s - 1] + AYAT[s - 1] }

        private val FOLD = mapOf('ɫ' to 'ل', 'ʀ' to 'ر', 'ŋ' to 'ن', 'ɱ' to 'م', 'Q' to 'ق', 'T' to 'ط', 'B' to 'ب', 'J' to 'ج', 'D' to 'د')
        private val SHORT = mapOf('a' to "\u064E", 'i' to "\u0650", 'u' to "\u064F")
        private val LONG = mapOf('ā' to "\u064Eا", 'ī' to "\u0650ي", 'ū' to "\u064Fو")

        /** how a word sounds in Tilawa's 45 symbols, back in Arabic letters with harakat (for «قُرئت: ...») */
        fun arabic(p: String): String {
            val o = StringBuilder()
            var prev = ' '
            for (c0 in p) {
                val c = FOLD[c0] ?: c0
                when {
                    c == '§' -> continue
                    SHORT.containsKey(c) -> { o.append(SHORT[c]); prev = ' ' }
                    LONG.containsKey(c) -> { o.append(LONG[c]); prev = ' ' }
                    c == prev -> { o.append('\u0651'); prev = ' ' }
                    else -> { o.append(c); prev = c }
                }
            }
            return o.toString()
        }
    }
}
