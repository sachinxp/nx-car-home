package app.carhome.launcher;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.SparseArray;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Tyre pressure, from NX TPMS. Listens to the sensors through the display's own Bluetooth, or through the ESP32 USB adapter
 * when that is plugged in, and sounds the alarm. Everything here runs on the main thread. TpmsService keeps it alive
 * while another app is in front.
 */
final class Tpms {
    static final String NAME = "Tyre pressure", SETTINGS = "Tyre settings";
    /** Just after the start nothing sounds yet, and a sensor that goes missing is heard for this long. */
    private static final int GRACE = 12000, BEEP = 6000;
    /** Android quietly turns a scan down after half an hour, so it is started again before that. */
    private static final int RESCAN = 15 * 60000;

    static final class Tyre {
        String mac;
        boolean muted;
        float psi, temp;
        /** When it was last heard, below 0 for not yet, and until when its alarm is silent, 0 for not. */
        long seen = -1, snoozed;
        Tyres.State state = Tyres.State.NONE;
        private boolean beeped;
        private boolean rings() { return state.alarm() && !muted && snoozed == 0; }
    }

    /** A sensor to choose from. */
    static final class Found {
        String mac, name;
        int rssi;
        float psi, temp;
    }

    static final Tyre[] tyres = new Tyre[Tyres.COUNT];
    static { for (int i = 0; i < tyres.length; i++) tyres[i] = new Tyre(); }
    static final Tyres.Rules rules = new Tyres.Rules();
    private static final Tyres.Format format = new Tyres.Format();
    static boolean bar, sound = true, voice = true;
    /** In the order they were heard, so the list doesn't jump about. */
    static final Map<String, Found> found = new LinkedHashMap<>();
    /** Set by the home screen while it is in front. */
    static Runnable onChange;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Context c;
    private static UsbLink link;
    private static boolean loaded, running, scanning, discovering, spoke;
    private static long since, scanAt, beepUntil;
    private static MediaPlayer player;
    private static ToneGenerator tone;

    private Tpms() {}

    // ---- Settings ----
    /** Whether the tyres have the large tile. If not, it is the map and nothing here runs. */
    static boolean on(Context any) { return Store.prefs(any).getBoolean("tyres", true); }

    static void on(Context any, boolean on) {
        Store.prefs(any).edit().putBoolean("tyres", on).apply();
        if (on) start(any); else stop(any);
    }

    /** Before anything else here is used, so that saving one setting can't wipe the others. */
    static void load(Context any) {
        if (loaded) return;
        loaded = true;
        c = any.getApplicationContext();
        link = new UsbLink(c, h -> heard(h.mac, h.name, h.rssi, h.data), Tpms::check);
        SharedPreferences s = Store.prefs(c);
        for (int i = 0; i < tyres.length; i++) {
            tyres[i].mac = s.getString("tyre " + i, null);
            tyres[i].muted = s.getBoolean("tyre muted " + i, false);
        }
        rules.low = s.getInt("tyre low", rules.low);
        rules.high = s.getInt("tyre high", rules.high);
        rules.hot = s.getInt("tyre hot", rules.hot);
        rules.late = s.getInt("tyre late", rules.late);
        rules.lost = s.getInt("tyre lost", rules.lost);
        rules.snooze = s.getInt("tyre snooze", rules.snooze);
        bar = s.getBoolean("tyre bar", bar);
        sound = s.getBoolean("tyre sound", sound);
        voice = s.getBoolean("tyre voice", voice);
        format.length = s.getInt("tyre format length", format.length);
        format.pressure = s.getInt("tyre format pressure", format.pressure);
        format.temp = s.getInt("tyre format temp", format.temp);
        format.minus = s.getInt("tyre format minus", format.minus);
        format.scale = s.getFloat("tyre format scale", format.scale);
    }

    static void save(Context any) {
        SharedPreferences.Editor e = Store.prefs(any).edit();
        for (int i = 0; i < tyres.length; i++) {
            if (tyres[i].mac == null) e.remove("tyre " + i); else e.putString("tyre " + i, tyres[i].mac);
            e.putBoolean("tyre muted " + i, tyres[i].muted);
        }
        e.putInt("tyre low", rules.low).putInt("tyre high", rules.high).putInt("tyre hot", rules.hot);
        e.putInt("tyre late", rules.late).putInt("tyre lost", rules.lost).putInt("tyre snooze", rules.snooze);
        e.putBoolean("tyre bar", bar).putBoolean("tyre sound", sound).putBoolean("tyre voice", voice);
        e.putInt("tyre format length", format.length).putInt("tyre format pressure", format.pressure).putInt("tyre format temp", format.temp);
        e.putInt("tyre format minus", format.minus).putFloat("tyre format scale", format.scale).apply();
        check();
    }

    /** Gives a tyre this sensor, or none. A sensor that was on another tyre moves. */
    static void pair(Context any, int tyre, String mac) {
        for (int i = 0; i < tyres.length; i++) {
            if (i != tyre && (mac == null || !mac.equals(tyres[i].mac))) continue;
            boolean muted = tyres[i].muted && i == tyre;
            tyres[i] = new Tyre();
            tyres[i].muted = muted;
        }
        Tyre t = tyres[tyre];
        t.mac = mac;
        Found f = mac == null ? null : found.get(mac);
        if (f != null) { // Heard a moment ago, so it has a figure already.
            t.psi = f.psi;
            t.temp = f.temp;
            t.seen = SystemClock.elapsedRealtime();
        }
        since = SystemClock.elapsedRealtime(); // No alarm straight away, and the new one gets the full time to speak up.
        save(any);
        if (paired() > 0) TpmsService.start(any); else TpmsService.stop(any);
    }

    /** Reads a settings backup of the NX TPMS app: sensors, limits and the sensors' format. Null if it isn't one, else what it held. */
    static String copy(Context any, String text) {
        try {
            JSONObject o = new JSONObject(text);
            if (!o.optString("app").equals("NX TPMS")) return null;
            JSONArray list = o.optJSONArray("sensors");
            String[] macs = new String[Tyres.COUNT];
            int n = 0;
            for (int i = 0; list != null && i < list.length(); i++) { // All of it first, so a bad file changes nothing.
                int at = Tyres.index(Tyres.KEY, list.getJSONObject(i).getString("position"));
                if (at < 0) return null;
                macs[at] = list.getJSONObject(i).getString("mac").toUpperCase(Locale.ROOT);
                n++;
            }
            JSONObject a = o.optJSONObject("alarm"), s = o.optJSONObject("settings"), p = o.optJSONObject("packet");
            if (p != null) {
                format.length = p.optInt("packetLength", format.length);
                format.pressure = p.optInt("pressureByteOffset", format.pressure);
                format.temp = p.optInt("tempByteOffset", format.temp);
                format.minus = p.optInt("tempOffset", format.minus);
                format.scale = (float) p.optDouble("pressureScaling", format.scale);
            }
            if (a != null) {
                rules.low = (int) Math.round(a.optDouble("pressureLow", rules.low));
                rules.high = (int) Math.round(a.optDouble("pressureHigh", rules.high));
                rules.hot = a.optInt("tempHigh", rules.hot);
                rules.snooze = Math.max(1, a.optInt("snoozeMin", rules.snooze));
            }
            String muted = "";
            if (s != null) {
                bar = s.optString("pressureUnit", "PSI").equalsIgnoreCase("BAR");
                sound = s.optBoolean("soundEnabled", sound);
                rules.late = Math.max(1, s.optInt("warningThresholdMin", rules.late));
                rules.lost = Math.max(rules.late + 1, s.optInt("deadTimeoutMin", rules.lost));
                muted = s.optString("mutedSensors", "").toUpperCase(Locale.ROOT);
            }
            if (n > 0) for (int i = 0; i < tyres.length; i++) {
                tyres[i] = new Tyre();
                tyres[i].mac = macs[i];
                tyres[i].muted = macs[i] != null && muted.contains(macs[i]);
            }
            since = SystemClock.elapsedRealtime();
            save(any);
            if (on(any)) start(any);
            return n == 0 ? "Limits copied. The file had no sensors" : "Copied " + n + (n == 1 ? " sensor" : " sensors") + " and the limits";
        } catch (JSONException e) {
            return null;
        }
    }

    static int paired() {
        int n = 0;
        for (Tyre t : tyres) if (t.mac != null) n++;
        return n;
    }

    // ---- Life ----
    /** From the screen in front. Newer Android doesn't let the service start from anywhere else. */
    static void start(Context any) {
        begin(any);
        if (!running) return;
        if (paired() > 0) TpmsService.start(c);
    }

    /** From the service too, which Android may bring back on its own. */
    static void begin(Context any) {
        load(any);
        if (running || !on(c)) return;
        running = true;
        spoke = false;
        since = SystemClock.elapsedRealtime();
        for (Tyre t : tyres) { t.seen = -1; t.snoozed = 0; t.beeped = false; }
        link.start();
        main.post(tick);
    }

    private static void stop(Context any) {
        TpmsService.stop(any);
        if (!running) return;
        running = discovering = false;
        main.removeCallbacks(tick);
        scan(false);
        link.stop();
        ring(false);
    }

    /** The adapter has just been plugged in. */
    static void plugged(Context any) {
        start(any);
        if (running) link.lookNow();
    }

    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            main.postDelayed(this, 1000);
            check();
        }
    };

    /** Once a second, and whenever something happened. */
    private static void check() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        listen(now);
        boolean ring = false, all = paired() > 0;
        for (Tyre t : tyres) {
            t.state = Tyres.state(t.mac != null, t.seen, since, now, t.psi, t.temp, rules);
            if (t.snoozed != 0 && now >= t.snoozed) t.snoozed = 0;
            if (t.state != Tyres.State.LOST) t.beeped = false;
            else if (!t.beeped && !t.muted && t.snoozed == 0) { t.beeped = true; beepUntil = now + BEEP; } // Once, and not until it is back.
            ring |= t.rings();
            all &= t.state != Tyres.State.WAITING;
        }
        ring(sound && now - since > GRACE && (ring || now < beepUntil));
        if (all && !spoke && now - since > GRACE) {
            spoke = true;
            if (voice && !Store.prefs(c).getBoolean("muted", false)) Welcome.say(c, Tyres.spoken(states()), null);
        }
        if (onChange != null) onChange.run();
    }

    static Tyres.State[] states() {
        Tyres.State[] s = new Tyres.State[tyres.length];
        for (int i = 0; i < s.length; i++) s[i] = tyres[i].state;
        return s;
    }

    private static void heard(String mac, String name, int rssi, byte[] data) {
        float[] r = Tyres.read(data, format);
        if (r == null) return;
        if (discovering && Tyres.likely(r)) {
            Found f = found.get(mac);
            if (f == null) {
                found.put(mac, f = new Found());
                f.mac = mac;
            }
            if (name != null && !name.isEmpty()) f.name = name;
            f.rssi = rssi;
            f.psi = r[0];
            f.temp = r[1];
        }
        for (Tyre t : tyres) {
            if (!mac.equalsIgnoreCase(t.mac)) continue;
            boolean first = t.seen < 0;
            t.psi = r[0];
            t.temp = r[1];
            t.seen = SystemClock.elapsedRealtime();
            if (first) check();
        }
    }

    // ---- Listening ----
    /** While the driver is choosing a sensor, everything that looks like one is collected. */
    static void discover(boolean on) {
        if (on == discovering || !running) return;
        discovering = on;
        found.clear();
        check();
    }

    /** The adapter if it is there, else the display's own Bluetooth. */
    private static void listen(long now) {
        List<String> macs = new ArrayList<>();
        for (Tyre t : tyres) if (t.mac != null) macs.add(t.mac);
        link.want(macs, discovering);
        boolean wanted = !link.connected() && (discovering || !macs.isEmpty()) && ready();
        if (scanning && (!wanted || now - scanAt > RESCAN)) scan(false);
        if (!scanning && wanted && now - scanAt > 8000) scan(true); // Android refuses more than five starts in half a minute.
    }

    private static BluetoothAdapter bluetooth() {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE); // Null on some displays.
        return m == null ? null : m.getAdapter();
    }

    private static boolean has(Context any, String permission) { return any.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    /** What the driver must allow for the display's own Bluetooth. Android counts looking for nearby devices as location. */
    static String[] asks() {
        List<String> l = new ArrayList<>();
        l.add(Manifest.permission.ACCESS_FINE_LOCATION);
        l.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) l.add(Manifest.permission.BLUETOOTH_SCAN);
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS);
        return l.toArray(new String[0]);
    }

    static boolean allowed(Context any) { return has(any, Manifest.permission.ACCESS_FINE_LOCATION) && (Build.VERSION.SDK_INT < 31 || has(any, Manifest.permission.BLUETOOTH_SCAN)); }

    private static boolean located() {
        LocationManager m = c.getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28) return m.isLocationEnabled();
        return m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    private static boolean ready() {
        BluetoothAdapter b = bluetooth();
        return b != null && b.isEnabled() && allowed(c);
    }

    /** Whether there is something for the driver to allow. Not with the adapter, which needs none of it. */
    static boolean asking(Context any) { return !link.connected() && bluetooth() != null && !allowed(any); }

    /** How the sensors are being heard, or what stands in the way. */
    static String source() {
        if (!running) return "Off";
        if (link.connected()) return "USB adapter connected";
        BluetoothAdapter b = bluetooth();
        if (b == null) return "No Bluetooth here. Plug in the USB adapter";
        if (!allowed(c)) return "Bluetooth is not allowed yet";
        if (!b.isEnabled()) return "Bluetooth is off";
        return located() ? "Listening by Bluetooth" : "Switch on location, or Bluetooth hears nothing";
    }

    private static void scan(boolean on) {
        BluetoothAdapter b = bluetooth();
        BluetoothLeScanner s = b == null || !b.isEnabled() ? null : b.getBluetoothLeScanner();
        scanning = false;
        if (on) scanAt = SystemClock.elapsedRealtime();
        try {
            if (s == null) return;
            if (!on) { s.stopScan(scan); scanAt = 0; return; }
            s.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
            scanning = true;
        } catch (RuntimeException e) { /* Not allowed, or Bluetooth has just gone off. Tried again soon. */ }
    }

    private static final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            ScanRecord record = r.getScanRecord();
            SparseArray<byte[]> data = record == null ? null : record.getManufacturerSpecificData();
            if (data == null) return;
            for (int i = 0; i < data.size(); i++) {
                if (Tyres.read(data.valueAt(i), format) == null) continue;
                heard(r.getDevice().getAddress(), record.getDeviceName(), r.getRssi(), data.valueAt(i));
                return;
            }
        }

        @Override public void onScanFailed(int error) { scanning = false; }
    };

    // ---- The alarm ----
    /** Whether the Snooze button has something to do. */
    static boolean ringing() {
        for (Tyre t : tyres) if (t.rings()) return true;
        return false;
    }

    static void snooze() {
        long now = SystemClock.elapsedRealtime();
        for (Tyre t : tyres) if (t.state.alarm()) t.snoozed = now + rules.snooze * 60000L;
        beepUntil = 0;
        check();
    }

    private static void ring(boolean on) {
        boolean was = player != null || tone != null;
        if (on == was) return;
        if (!on) {
            if (player != null) player.release();
            if (tone != null) tone.release();
            player = null;
            tone = null;
            notice(false);
            return;
        }
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            p.setDataSource(c, Settings.System.DEFAULT_ALARM_ALERT_URI);
            p.setLooping(true);
            p.prepare();
            p.start();
            player = p;
        } catch (IOException | RuntimeException e) { // Many car displays come without an alarm sound.
            p.release();
            try {
                tone = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
                tone.startTone(ToneGenerator.TONE_SUP_ERROR);
            } catch (RuntimeException x) { tone = null; }
        }
        notice(onChange == null);
    }

    /** With another app in front, such as a map, a notice says which tyre it is and can silence it. */
    private static void notice(boolean show) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        if (!show) { m.cancel(3); return; }
        NotificationChannel ch = new NotificationChannel("tyre alarm", "Tyre alarm", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null); // The alarm itself is heard already.
        m.createNotificationChannel(ch);
        // As the home screen it must stay unnamed, or there would be two of it.
        Intent home = Home.on(c) ? new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME) : new Intent(c, HomeActivity.class);
        PendingIntent open = PendingIntent.getActivity(c, 0, home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent quiet = PendingIntent.getService(c, 0, new Intent(c, TpmsService.class).setAction(TpmsService.SNOOZE), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n = new Notification.Builder(c, "tyre alarm").setSmallIcon(R.drawable.ic_tyre).setCategory(Notification.CATEGORY_ALARM);
        n.setContentTitle(Tyres.summary(states())).setContentText("Tap to see the tyres").setContentIntent(open);
        n.addAction(new Notification.Action.Builder(null, "Snooze " + rules.snooze + " min", quiet).build());
        try { m.notify(3, n.build()); } catch (RuntimeException e) { /* The sound has to do. */ }
    }
}
