package com.voiceloop.app;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SmsMessage;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.util.ArrayList;

/**
 * SmsPlugin
 * ---------
 * Custom Capacitor plugin that gives the VoiceLoop WebView the ability to:
 *   - sendSms({to, body})        -> send an SMS via SmsManager
 *   - listMessages({limit})      -> read the inbox (content://sms/inbox)
 *   - startListening()           -> register a runtime BroadcastReceiver for
 *                                   incoming SMS and forward them to JS as the
 *                                   "smsReceived" event
 *   - stopListening()            -> unregister the receiver
 *   - checkPermissions()/requestPermissions() -> standard Capacitor permission
 *                                   plumbing for READ_SMS / SEND_SMS / RECEIVE_SMS
 *
 * The matching JS side is native/web-bridge.js (window.VoiceLoopNative).
 *
 * NOTE on background delivery: a registered receiver inside an Activity-bound
 * plugin only fires while the process is alive. To keep receiving SMS with the
 * screen off we ALSO declare a manifest receiver + the foreground service
 * (VoiceLoopForegroundService). See AndroidManifest-additions.xml.
 */
@CapacitorPlugin(
    name = "Sms",
    permissions = {
        @Permission(alias = "sms", strings = {
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS
        })
    }
)
public class SmsPlugin extends Plugin {

    private static final String SMS_RECEIVED_ACTION = "android.provider.Telephony.SMS_RECEIVED";

    // Runtime receiver used while the app/WebView is foregrounded.
    private BroadcastReceiver smsReceiver;
    private boolean listening = false;

    // ---------------------------------------------------------------------
    // sendSms({ to: String, body: String })
    // ---------------------------------------------------------------------
    @PluginMethod
    public void sendSms(PluginCall call) {
        String to = call.getString("to");
        String body = call.getString("body");

        if (to == null || to.trim().isEmpty()) {
            call.reject("Missing 'to' (recipient phone number).");
            return;
        }
        if (body == null) {
            call.reject("Missing 'body' (message text).");
            return;
        }

        if (getPermissionState("sms") != PermissionState.GRANTED) {
            // Re-request, then retry this same call.
            requestPermissionForAlias("sms", call, "sendSmsPermsCallback");
            return;
        }

        doSendSms(call, to, body);
    }

    @PermissionCallback
    private void sendSmsPermsCallback(PluginCall call) {
        if (getPermissionState("sms") == PermissionState.GRANTED) {
            doSendSms(call, call.getString("to"), call.getString("body"));
        } else {
            call.reject("SEND_SMS permission denied.");
        }
    }

    private void doSendSms(PluginCall call, String to, String body) {
        try {
            SmsManager smsManager;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                smsManager = getContext().getSystemService(SmsManager.class);
            } else {
                smsManager = SmsManager.getDefault();
            }

            // divideMessage handles long bodies (>160 chars) by splitting into parts.
            ArrayList<String> parts = smsManager.divideMessage(body);
            if (parts.size() > 1) {
                smsManager.sendMultipartTextMessage(to, null, parts, null, null);
            } else {
                smsManager.sendTextMessage(to, null, body, null, null);
            }

            JSObject ret = new JSObject();
            ret.put("sent", true);
            ret.put("to", to);
            ret.put("parts", parts.size());
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Failed to send SMS: " + e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------------
    // listMessages({ limit?: Number })  -> { messages: [{address, body, date, read, type}] }
    // ---------------------------------------------------------------------
    @PluginMethod
    public void listMessages(PluginCall call) {
        if (getPermissionState("sms") != PermissionState.GRANTED) {
            requestPermissionForAlias("sms", call, "listMessagesPermsCallback");
            return;
        }
        doListMessages(call);
    }

    @PermissionCallback
    private void listMessagesPermsCallback(PluginCall call) {
        if (getPermissionState("sms") == PermissionState.GRANTED) {
            doListMessages(call);
        } else {
            call.reject("READ_SMS permission denied.");
        }
    }

    private void doListMessages(PluginCall call) {
        int limit = call.getInt("limit", 20);

        JSArray messages = new JSArray();
        Cursor cursor = null;
        try {
            String[] projection = new String[]{
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.READ,
                Telephony.Sms.TYPE
            };

            cursor = getContext().getContentResolver().query(
                Telephony.Sms.Inbox.CONTENT_URI,   // content://sms/inbox
                projection,
                null,
                null,
                Telephony.Sms.DATE + " DESC"        // newest first
            );

            if (cursor != null) {
                int count = 0;
                int idxAddr = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
                int idxBody = cursor.getColumnIndex(Telephony.Sms.BODY);
                int idxDate = cursor.getColumnIndex(Telephony.Sms.DATE);
                int idxRead = cursor.getColumnIndex(Telephony.Sms.READ);
                int idxType = cursor.getColumnIndex(Telephony.Sms.TYPE);

                while (cursor.moveToNext() && count < limit) {
                    JSObject msg = new JSObject();
                    msg.put("address", idxAddr >= 0 ? cursor.getString(idxAddr) : null);
                    msg.put("body", idxBody >= 0 ? cursor.getString(idxBody) : null);
                    msg.put("date", idxDate >= 0 ? cursor.getLong(idxDate) : 0L);
                    msg.put("read", idxRead >= 0 && cursor.getInt(idxRead) == 1);
                    msg.put("type", idxType >= 0 ? cursor.getInt(idxType) : 1);
                    messages.put(msg);
                    count++;
                }
            }

            JSObject ret = new JSObject();
            ret.put("messages", messages);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Failed to read inbox: " + e.getMessage(), e);
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    // ---------------------------------------------------------------------
    // startListening() / stopListening()
    // ---------------------------------------------------------------------
    @PluginMethod
    public void startListening(PluginCall call) {
        if (getPermissionState("sms") != PermissionState.GRANTED) {
            requestPermissionForAlias("sms", call, "startListeningPermsCallback");
            return;
        }
        doStartListening();
        call.resolve();
    }

    @PermissionCallback
    private void startListeningPermsCallback(PluginCall call) {
        if (getPermissionState("sms") == PermissionState.GRANTED) {
            doStartListening();
            call.resolve();
        } else {
            call.reject("RECEIVE_SMS permission denied.");
        }
    }

    private void doStartListening() {
        if (listening) return;

        smsReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !SMS_RECEIVED_ACTION.equals(intent.getAction())) {
                    return;
                }
                // Telephony.Sms.Intents handles multipart concatenation for us.
                SmsMessage[] sms = Telephony.Sms.Intents.getMessagesFromIntent(intent);
                if (sms == null || sms.length == 0) return;

                // A long message arrives as several SmsMessage parts; stitch the body.
                StringBuilder bodyBuilder = new StringBuilder();
                String from = sms[0].getOriginatingAddress();
                for (SmsMessage part : sms) {
                    bodyBuilder.append(part.getMessageBody());
                }

                JSObject data = new JSObject();
                data.put("address", from);
                data.put("body", bodyBuilder.toString());
                data.put("date", System.currentTimeMillis());
                // Forward to JS: VoiceLoopNative.onIncomingSms(cb) listens for this.
                notifyListeners("smsReceived", data, true);
            }
        };

        IntentFilter filter = new IntentFilter(SMS_RECEIVED_ACTION);
        // SMS_RECEIVED is a protected broadcast; high priority lets us see it early.
        filter.setPriority(999);

        // RECEIVER_EXPORTED is required because the OS (a different process) sends
        // this broadcast. Use the API-33+ flagged registration when available.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getContext().registerReceiver(smsReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            getContext().registerReceiver(smsReceiver, filter);
        }
        listening = true;
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        if (listening && smsReceiver != null) {
            try {
                getContext().unregisterReceiver(smsReceiver);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered; safe to ignore.
            }
            smsReceiver = null;
            listening = false;
        }
        call.resolve();
    }

    // ---------------------------------------------------------------------
    // Foreground service control (keeps SMS + TTS alive with the screen off)
    // ---------------------------------------------------------------------
    @PluginMethod
    public void startForegroundService(PluginCall call) {
        Intent intent = new Intent(getContext(), VoiceLoopForegroundService.class);
        intent.setAction(VoiceLoopForegroundService.ACTION_START);
        ContextCompat.startForegroundService(getContext(), intent);
        call.resolve();
    }

    @PluginMethod
    public void stopForegroundService(PluginCall call) {
        Intent intent = new Intent(getContext(), VoiceLoopForegroundService.class);
        intent.setAction(VoiceLoopForegroundService.ACTION_STOP);
        getContext().startService(intent);
        call.resolve();
    }

    // ---------------------------------------------------------------------
    // Lifecycle: make sure we don't leak the runtime receiver.
    // ---------------------------------------------------------------------
    @Override
    protected void handleOnDestroy() {
        if (listening && smsReceiver != null) {
            try {
                getContext().unregisterReceiver(smsReceiver);
            } catch (IllegalArgumentException ignored) {
            }
        }
        super.handleOnDestroy();
    }
}
