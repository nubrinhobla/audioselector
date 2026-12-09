package br.com.audioselector.tv.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.com.audioselector.tv.data.AndroidTvAudioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Como `hal.audio.out.hdmi`, `hal.audio.out` e o mixer ALSA `IEC958` no LineageOS 21 x86_64
 * não são propriedades `persist.*`, este Receiver reaplica automaticamente no boot do PC
 * a porta HDMI da GPU e todos os formatos 2.0..Dolby Atmos escolhidos pelo usuário.
 */
class AlsaHdmiBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engine = AndroidTvAudioEngine(context.applicationContext)
                engine.reapplySavedX86HdmiConfigOnBoot()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
