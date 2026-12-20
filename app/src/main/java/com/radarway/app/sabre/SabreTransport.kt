package com.radarway.app.sabre

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.radarway.app.core.SabreProtocol

/**
 * The only seam between [SabreHost] and Android broadcasts, so the host logic is testable on
 * the JVM with a fake.
 */
interface SabreTransport {
    /**
     * Sends an explicit broadcast to the plugin's `MainBroadcastReceiver` with [data] in the
     * `"data"` string extra. Returns false when the broadcast could not be sent.
     */
    fun sendToPlugin(packageName: String, action: String, data: String): Boolean

    /**
     * Same as [sendToPlugin] with additional string extras (e.g. the `response_action` extra some
     * plugins read as a fallback). The default implementation drops the extras so lightweight
     * fakes only need to implement the three-argument form.
     */
    fun sendToPlugin(
        packageName: String,
        action: String,
        data: String,
        extras: Map<String, String>
    ): Boolean = sendToPlugin(packageName, action, data)

    /**
     * Registers a receiver for replies on [responseAction]. [onReply] receives the sender
     * package when the platform can tell us (API 34+, best effort, otherwise `null`) and the
     * `"data"` extra. Returns an idempotent unregister function.
     */
    fun registerReplyReceiver(
        responseAction: String,
        onReply: (packageName: String?, data: String?) -> Unit
    ): () -> Unit
}

/**
 * Production transport: explicit broadcasts via `setPackage` + `setComponent` (research §3.1).
 *
 * Reply receivers are registered `RECEIVER_EXPORTED`: the plugin answers with a broadcast
 * addressed to our package (`setPackage(hostPackage)`) from *its* process, and Android 13+
 * silently drops cross-app broadcasts aimed at a `RECEIVER_NOT_EXPORTED` receiver — which is
 * exactly why replies never arrived. The reply body is validated by [SabreHost]
 * (`package_name` must equal the plugin we handshook with), and the sender package is checked
 * on API 34+ where the platform exposes it.
 *
 * Sender identity is only readable from API 34 (`getSentFromPackage`); on older releases the
 * package is passed as `null` and [SabreHost] validates the reply body instead.
 */
class AndroidSabreTransport(private val context: Context) : SabreTransport {

    override fun sendToPlugin(packageName: String, action: String, data: String): Boolean =
        sendToPlugin(packageName, action, data, emptyMap())

    override fun sendToPlugin(
        packageName: String,
        action: String,
        data: String,
        extras: Map<String, String>
    ): Boolean {
        return try {
            val intent = Intent(action)
                .setPackage(packageName)
                .setComponent(ComponentName(packageName, packageName + SabreProtocol.RECEIVER_CLASS_SUFFIX))
                .putExtra("data", data)
            for ((key, value) in extras) intent.putExtra(key, value)
            context.sendBroadcast(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun registerReplyReceiver(
        responseAction: String,
        onReply: (packageName: String?, data: String?) -> Unit
    ): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val data = try {
                    intent?.getStringExtra("data")
                } catch (e: Exception) {
                    null
                }
                val sender = if (Build.VERSION.SDK_INT >= 34) {
                    try {
                        @Suppress("DEPRECATION")
                        sentFromPackage
                    } catch (e: Exception) {
                        null
                    }
                } else {
                    null
                }
                try {
                    onReply(sender, data)
                } catch (e: Exception) {
                    // A reply consumer must never crash the receiver.
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(responseAction),
            ContextCompat.RECEIVER_EXPORTED
        )
        var unregistered = false
        return {
            if (!unregistered) {
                unregistered = true
                try {
                    context.unregisterReceiver(receiver)
                } catch (e: Exception) {
                    // Already unregistered or context torn down; nothing to do.
                }
            }
        }
    }
}
