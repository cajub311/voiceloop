package com.voiceloop.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

/**
 * VoiceLoopForegroundService
 * --------------------------
 * A foreground service whose only job is to keep the VoiceLoop process alive
 * and de-prioritised-from-being-killed while the screen is off / phone locked,
 * so that:
 *   - the SMS BroadcastReceiver keeps firing, and
 *   - text-to-speech / the WebView's JS timers keep running.
 *
 * Android requires a persistent, user-visible notification for any foreground
 * service. We also grab a partial WakeLock so the CPU stays awake to handle
 * incoming SMS and run TTS even with the display off.
 *
 * Start/stop it from JS via Sms.startForegroundService() / stopForegroundService()
 * (see SmsPlugin). The service must also be declared in the manifest with the
 * right foregroundServiceType — see AndroidManifest-additions.xml.
 */
public class VoiceLoopForegroundService extends Service {

    public static final String ACTION_START = "com.voiceloop.app.action.START";
    public static final String ACTION_STOP = "com.voiceloop.app.action.STOP";

    private static final String CHANNEL_ID = "voiceloop_active";
    private static final int NOTIFICATION_ID = 4711;

    @Nullable
    private PowerManager.WakeLock wakeLock;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            stopForeground(true);
            releaseWakeLock();
            stopSelf();
            return START_NOT_STICKY;
        }

        // ACTION_START (or null): promote to foreground.
        Notification notification = buildNotification();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // dataSync (or microphone, if you wire up native STT) is an allowed type.
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        acquireWakeLock();

        // START_STICKY: if the OS kills us under memory pressure, restart the
        // service (with a null intent) so listening resumes automatically.
        return START_STICKY;
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "VoiceLoop::ForegroundWakeLock"
        );
        // Timeout guard (10 min) so a bug can never drain the battery forever.
        wakeLock.acquire(10 * 60 * 1000L);
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    private Notification buildNotification() {
        // Tapping the notification re-opens the app's main activity.
        Intent launchIntent = new Intent(this, getMainActivityClass());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, launchIntent, flags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("VoiceLoop is active")
            .setContentText("Listening for texts and ready to reply, even with the screen off.")
            // android.R.drawable.ic_dialog_email is always available; swap for your
            // own res/drawable/ic_notification once you add one.
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "VoiceLoop background activity",
                NotificationManager.IMPORTANCE_LOW   // LOW = no sound, minimal intrusion
            );
            channel.setDescription("Keeps VoiceLoop listening for SMS while locked.");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    /**
     * Resolve the Capacitor-generated MainActivity without a hard compile-time
     * reference (its package is the same appId, but reflecting avoids a circular
     * source dependency if you relocate the plugin).
     */
    private Class<?> getMainActivityClass() {
        try {
            return Class.forName("com.voiceloop.app.MainActivity");
        } catch (ClassNotFoundException e) {
            // Fallback: Capacitor's bridge activity.
            try {
                return Class.forName("com.getcapacitor.BridgeActivity");
            } catch (ClassNotFoundException ex) {
                throw new RuntimeException("No launch activity found", ex);
            }
        }
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        // Not a bound service.
        return null;
    }
}
