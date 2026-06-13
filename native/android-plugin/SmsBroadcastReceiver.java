package com.voiceloop.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import androidx.core.content.ContextCompat;

/**
 * SmsBroadcastReceiver
 * --------------------
 * A MANIFEST-DECLARED receiver (see AndroidManifest-additions.xml). Unlike the
 * runtime receiver registered inside SmsPlugin (which only fires while the
 * process is alive), this manifest receiver is started by the OS even if
 * VoiceLoop's process was killed. When a text arrives with the screen off, the
 * OS spins up this receiver, which then ensures the foreground service is
 * running so the rest of the app (TTS, the WebView listener) wakes up too.
 *
 * It also persists the latest incoming message into the service via an intent
 * extra so JS can pick it up on the next launch/resume even if the WebView
 * wasn't attached at delivery time.
 */
public class SmsBroadcastReceiver extends BroadcastReceiver {

    private static final String SMS_RECEIVED_ACTION = "android.provider.Telephony.SMS_RECEIVED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }

        SmsMessage[] sms = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (sms == null || sms.length == 0) return;

        StringBuilder body = new StringBuilder();
        String from = sms[0].getOriginatingAddress();
        for (SmsMessage part : sms) {
            body.append(part.getMessageBody());
        }

        // Make sure the foreground service is up so the app can react (speak the
        // text aloud, let the user dictate a reply) even though we were closed.
        Intent svc = new Intent(context, VoiceLoopForegroundService.class);
        svc.setAction(VoiceLoopForegroundService.ACTION_START);
        svc.putExtra("incoming_from", from);
        svc.putExtra("incoming_body", body.toString());
        svc.putExtra("incoming_date", System.currentTimeMillis());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, svc);
        } else {
            context.startService(svc);
        }
    }
}
