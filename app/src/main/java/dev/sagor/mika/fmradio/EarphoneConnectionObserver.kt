package dev.sagor.mika.fmradio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Abstraction for wired earphone detection so [EarphoneConnectionObserver]
 * and [FmRadioViewModel] can be unit-tested cleanly.
 */
interface EarphoneStateSource {
    fun isWiredEarphoneConnected(): Boolean
    fun observeConnectionChanges(): Flow<Boolean>
}

/**
 * Real Android wired headset / earphone observer using [AudioManager] device output checks
 * and [AudioManager.ACTION_HEADSET_PLUG] broadcasts.
 *
 * Used strictly for a non-blocking advisory hint in the Hardware FM Radio screen.
 */
class AndroidEarphoneStateSource(
    context: Context
) : EarphoneStateSource {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    override fun isWiredEarphoneConnected(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.any { device ->
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        }.getOrDefault(false)
    }

    override fun observeConnectionChanges(): Flow<Boolean> = callbackFlow {
        trySend(isWiredEarphoneConnected())

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_HEADSET_PLUG) {
                    val pluggedState = intent.getIntExtra("state", -1)
                    val connected = when (pluggedState) {
                        1 -> true
                        0 -> isWiredEarphoneConnected()
                        else -> isWiredEarphoneConnected()
                    }
                    trySend(connected)
                }
            }
        }

        val filter = IntentFilter(AudioManager.ACTION_HEADSET_PLUG)
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        awaitClose {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }.distinctUntilChanged()
}

/**
 * Observes wired earphone connection state for advisory antenna hints.
 * Never blocks any FM radio control when earphones are disconnected.
 */
class EarphoneConnectionObserver(
    private val source: EarphoneStateSource
) {
    constructor(context: Context) : this(AndroidEarphoneStateSource(context))

    fun currentState(): Boolean = source.isWiredEarphoneConnected()

    fun observe(): Flow<Boolean> = source.observeConnectionChanges().distinctUntilChanged()
}
