package dev.gianpaj.quietcue

import android.os.Process
import java.io.BufferedReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

// Only Shizuku instantiates this service. Neither the command nor its timeout comes from IPC.
class TrackerWindow : ITrackerWindow.Stub() {
    private var guard: java.lang.Process? = null
    private var result: BufferedReader? = null

    @Synchronized override fun openWindow(): Boolean {
        if (Process.myUid() != 2000 || guard != null) return false
        // The shell closes the window on timeout or on EOF if this service dies.
        val script = """
            trap 'cmd sensorservice restrict-ht && echo restored' EXIT
            trap 'exit 1' HUP TERM INT
            cmd sensorservice unrestrict-ht || exit 1
            echo enabled
            read -t 10 done || :
        """.trimIndent()
        val child = ProcessBuilder("/system/bin/sh", "-c", script).start()
        guard = child
        result = child.inputStream.bufferedReader()
        return result?.readLine() == "enabled"
    }

    @Synchronized override fun restore(): Boolean {
        val child = guard ?: return true
        runCatching { child.outputStream.close() }
        val restored = runCatching {
            child.waitFor(2, TimeUnit.SECONDS) && result?.readLine() == "restored"
        }.getOrDefault(false)
        if (!restored) {
            val fallback = ProcessBuilder("/system/bin/cmd", "sensorservice", "restrict-ht").start()
            if (!fallback.waitFor(2, TimeUnit.SECONDS) || fallback.exitValue() != 0) return false
        }
        guard = null
        result?.close()
        result = null
        return true
    }

    override fun destroy() {
        try { restore() } finally { exitProcess(0) }
    }
}
