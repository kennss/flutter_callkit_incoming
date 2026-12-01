/**
 * @file        KeyguardCallGrant.kt
 * @description SnowChat fork (SC-37, decisions D7 / D15) — the in-process
 *              proof that lets the host app show a call over the keyguard,
 *              and the "a call may show over the keyguard" value itself.
 *
 *              (a) A user accept: every accept the user makes (the
 *              notification's Accept, the full-screen Accept) passes through
 *              TransparentActivity.onCreate, which records the call id here
 *              synchronously, BEFORE it starts the host Activity. The host
 *              Activity turns the value on only when the id in its intent is
 *              recorded — once (the record is consumed), within 60 s.
 *              TransparentActivity is not exported, so no other app can make
 *              a record; an intent alone (the host Activity is exported)
 *              proves nothing.
 *              (b) A call the app started: the host's Dart side sets the
 *              value while a call is outgoing / connecting / active (D15).
 *
 *              It is turned off by: the Telecom connection finishing
 *              (CallkitConnection.finishWithCause), the receiver's ENDED /
 *              DECLINE / TIMEOUT, and the app (setAllowed(false)).
 * @author      Kennt Kim
 * @company     Calida Lab
 * @created     2026-12-01
 * @lastUpdated 2026-12-01
 *
 * @functions
 *  - KeyguardCallGrant.recordAccept(id): a user accepted this call (TransparentActivity)
 *  - KeyguardCallGrant.consumeAccept(id): true once for a recorded id younger than 60 s
 *  - KeyguardCallGrant.forget(id): drop a record (the call ended, was declined, timed out)
 *  - KeyguardCallGrant.setAllowed(allowed) / allowed: the value; listeners hear every change
 *  - KeyguardCallGrant.addListener / removeListener: the host Activity follows the value
 *
 * Notes:
 *  - Process memory only: a process that died loses the records, and a
 *    cold start through Accept records again in the new process before the
 *    host Activity starts.
 *  - Listeners are called on the main thread.
 */

package com.hiennv.flutter_callkit_incoming

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

object KeyguardCallGrant {

    /** How long a recorded accept proves anything. */
    private const val ACCEPT_TTL_MS = 60_000L

    /** Call id → when the accept was recorded (elapsedRealtime). */
    private val accepts = HashMap<String, Long>()

    @Volatile
    var allowed: Boolean = false
        private set

    private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** A user accepted [callId] (TransparentActivity, before it starts the app). */
    @Synchronized
    fun recordAccept(callId: String) {
        if (callId.isEmpty()) return
        prune()
        accepts[callId] = SystemClock.elapsedRealtime()
    }

    /** True once for an accept recorded for [callId] within the last 60 s. */
    @Synchronized
    fun consumeAccept(callId: String): Boolean {
        if (callId.isEmpty()) return false
        prune()
        return accepts.remove(callId) != null
    }

    /** The call ended, was declined or timed out: its record goes. */
    @Synchronized
    fun forget(callId: String) {
        accepts.remove(callId)
    }

    /** Set the value; listeners hear it when it changes. */
    fun setAllowed(value: Boolean) {
        if (allowed == value) return
        allowed = value
        val notify = Runnable { listeners.forEach { it(value) } }
        if (Looper.myLooper() == Looper.getMainLooper()) notify.run() else main.post(notify)
    }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    private fun prune() {
        val now = SystemClock.elapsedRealtime()
        accepts.entries.removeAll { now - it.value > ACCEPT_TTL_MS }
    }
}
