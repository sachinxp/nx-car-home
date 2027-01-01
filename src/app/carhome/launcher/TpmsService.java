package app.carhome.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

/** Keeps Tpms listening while a map or a video is in front. */
public class TpmsService extends Service {
    static final String SNOOZE = "snooze";

    static void start(Context c) {
        try { c.startForegroundService(new Intent(c, TpmsService.class)); } catch (RuntimeException e) { /* Tried again the next time the home screen shows. */ }
    }

    static void stop(Context c) { c.stopService(new Intent(c, TpmsService.class)); }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("tyres", "Tyre pressure", NotificationManager.IMPORTANCE_MIN));
        try {
            startForeground(2, new Notification.Builder(this, "tyres").setSmallIcon(R.drawable.ic_tyre).setContentTitle("Watching the tyre pressure").build());
        } catch (RuntimeException e) { // Android restarted it in the background, which newer versions refuse.
            stopSelf();
            return;
        }
        Tpms.begin(this);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && SNOOZE.equals(i.getAction())) Tpms.snooze();
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
