package dev.gianpaj.quietcue

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.IBinder
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku

private suspend fun authorize() {
    check(Shizuku.pingBinder()) { "Start Shizuku on this phone, then reopen QuietCue." }
    check(Shizuku.getUid() == 2000) { "Use Shizuku in wireless debugging mode." }
    if (Shizuku.checkSelfPermission() == PERMISSION_GRANTED) return
    val answer = CompletableDeferred<Boolean>()
    val callback = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == 37) answer.complete(result == PERMISSION_GRANTED)
    }
    Shizuku.addRequestPermissionResultListener(callback)
    try {
        Shizuku.requestPermission(37)
        check(withTimeoutOrNull(60_000) { answer.await() } == true) {
            "Allow QuietCue in Shizuku's authorized apps."
        }
    } finally {
        Shizuku.removeRequestPermissionResultListener(callback)
    }
}

suspend fun withTrackerWindow(context: Context, register: suspend () -> Unit) {
    authorize()
    val args = Shizuku.UserServiceArgs(ComponentName(context, TrackerWindow::class.java))
        .processNameSuffix("tracker").daemon(false).version(1)
    val connected = CompletableDeferred<ITrackerWindow>()
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            connected.complete(ITrackerWindow.Stub.asInterface(binder))
        }
        override fun onServiceDisconnected(name: ComponentName) {
            connected.completeExceptionally(IllegalStateException("Shizuku disconnected."))
        }
    }
    try {
        Shizuku.bindUserService(args, connection)
        val window = withTimeoutOrNull(8_000) { connected.await() }
            ?: error("Shizuku could not start the tracker helper.")
        try {
            check(withContext(Dispatchers.IO) { window.openWindow() }) {
                "SensorService refused temporary access."
            }
            register()
        } finally {
            val restored = withContext(NonCancellable + Dispatchers.IO) {
                runCatching { window.restore() }.getOrDefault(false)
            }
            check(restored) { "Could not verify restoration. The phone timer expires after 10 seconds." }
        }
    } finally {
        runCatching { Shizuku.unbindUserService(args, connection, true) }
    }
}
