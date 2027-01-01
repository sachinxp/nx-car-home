package app.carhome.launcher;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The ESP32 adapter from NX TPMS, which listens for the sensors on displays that have no Bluetooth of their own.
 * Looks for it every few seconds, says hello, tells it which sensors to pass on, and starts over when it goes quiet.
 * The same steps and times as in NX TPMS. Everything here runs on the main thread, apart from the two calls from the serial port.
 */
final class UsbLink {
    private static final String ALLOW = "app.carhome.launcher.USB";
    private static final int TICK = 500, LOOK = 3000, HELLO = 700, GIVE_UP = 8000, QUIET = 6500, ASK_AGAIN = 30000, FOLLOW = 800, DISCOVER = 1500;

    private final Context c;
    private final UsbManager usb;
    private final Consumer<Tyres.Heard> heard;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Long> askedAt = new HashMap<>();
    private final StringBuilder line = new StringBuilder(), pending = new StringBuilder();

    private boolean started, connected, discovering, draining;
    private List<String> macs = new ArrayList<>();
    private UsbSerialPort port;
    private SerialInputOutputManager io;
    private UsbDevice device;
    private long lookedAt, openedAt, helloAt, heardAt;

    UsbLink(Context c, Consumer<Tyres.Heard> heard, Runnable changed) {
        this.c = c;
        this.heard = heard;
        this.changed = changed;
        usb = (UsbManager) c.getSystemService(Context.USB_SERVICE); // Null on a display without USB.
    }

    boolean connected() { return connected; }

    void start() {
        if (started || usb == null) return;
        started = true;
        IntentFilter f = new IntentFilter(ALLOW);
        f.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(plugs, f, Context.RECEIVER_NOT_EXPORTED); else c.registerReceiver(plugs, f);
        lookNow();
        main.post(tick);
    }

    void stop() {
        if (!started) return;
        started = false;
        main.removeCallbacks(tick);
        c.unregisterReceiver(plugs);
        close();
    }

    void lookNow() { lookedAt = SystemClock.elapsedRealtime() - LOOK; }

    /** What the adapter should pass on: these sensors, or everything while the driver is choosing one. */
    void want(List<String> macs, boolean discovering) {
        if (this.macs.equals(macs) && this.discovering == discovering) return;
        this.macs = new ArrayList<>(macs);
        this.discovering = discovering;
        if (connected) configure();
    }

    private void configure() { write(discovering ? Tyres.discover(DISCOVER) : Tyres.follow(macs, FOLLOW)); }

    private void hello() {
        helloAt = SystemClock.elapsedRealtime();
        write(Tyres.hello());
    }

    private void write(String frame) { if (io != null) io.writeAsync(frame.getBytes(StandardCharsets.US_ASCII)); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            long now = SystemClock.elapsedRealtime();
            if (port == null) {
                if (now - lookedAt >= LOOK) { lookedAt = now; look(); }
            } else if (!connected) {
                if (now - openedAt > GIVE_UP) close(); else if (now - helloAt >= HELLO) hello();
            } else if (now - heardAt > QUIET) close(); // It says something every two seconds, so it is gone or stuck.
            main.postDelayed(this, TICK);
        }
    };

    private void look() {
        List<UsbSerialDriver> all;
        try { all = UsbSerialProber.getDefaultProber().findAllDrivers(usb); } catch (RuntimeException e) { return; }
        for (UsbSerialDriver d : all) {
            if (!usb.hasPermission(d.getDevice())) ask(d.getDevice()); else if (open(d)) return;
        }
    }

    private void ask(UsbDevice d) {
        long now = SystemClock.elapsedRealtime();
        Long last = askedAt.get(d.getDeviceName());
        if (last != null && now - last < ASK_AGAIN) return;
        askedAt.put(d.getDeviceName(), now);
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0; // Android writes its answer into it.
        try { usb.requestPermission(d, PendingIntent.getBroadcast(c, 0, new Intent(ALLOW).setPackage(c.getPackageName()), flags)); } catch (RuntimeException e) { /* Some displays can't ask. */ }
    }

    private boolean open(UsbSerialDriver d) {
        UsbSerialPort p = null;
        try {
            UsbDeviceConnection to = usb.openDevice(d.getDevice());
            if (to == null || d.getPorts().isEmpty()) return false;
            p = d.getPorts().get(0);
            p.open(to);
            p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            // These two lines also reset the ESP32 or hold it in its loader, so both stay off. Not every chip has them.
            try { p.setDTR(false); } catch (IOException | RuntimeException e) { /* Not here. */ }
            try { p.setRTS(false); } catch (IOException | RuntimeException e) { /* Not here. */ }
            SerialInputOutputManager m = new SerialInputOutputManager(p, new Serial(p));
            m.start();
            port = p;
            io = m;
            device = d.getDevice();
            line.setLength(0);
            openedAt = heardAt = SystemClock.elapsedRealtime();
            hello();
            return true;
        } catch (IOException | RuntimeException e) {
            if (p != null) try { p.close(); } catch (IOException | RuntimeException x) { /* Was not open. */ }
            return false;
        }
    }

    private void close() {
        boolean was = connected;
        SerialInputOutputManager m = io;
        UsbSerialPort p = port;
        connected = false;
        io = null;
        port = null;
        device = null;
        line.setLength(0);
        synchronized (pending) { pending.setLength(0); }
        if (m != null) { m.setListener(null); m.stop(); }
        if (p != null) try { p.close(); } catch (IOException | RuntimeException e) { /* Already gone. */ }
        lookedAt = SystemClock.elapsedRealtime();
        if (was) changed.run();
    }

    /** Collects what arrives and hands it over ten times a second at most, so a noisy line can't slow the screen down. */
    private final class Serial implements SerialInputOutputManager.Listener {
        private final UsbSerialPort from;
        Serial(UsbSerialPort from) { this.from = from; }

        @Override public void onNewData(byte[] data) {
            synchronized (pending) {
                pending.append(new String(data, StandardCharsets.ISO_8859_1));
                if (pending.length() > 8192) pending.delete(0, pending.length() - 8192);
                if (draining) return;
                draining = true;
            }
            main.postDelayed(UsbLink.this::drain, 100);
        }

        @Override public void onRunError(Exception e) { main.post(() -> { if (port == from) close(); }); }
    }

    private void drain() {
        synchronized (pending) {
            draining = false;
            if (io != null) line.append(pending);
            pending.setLength(0);
        }
        for (int i; (i = line.indexOf("\n")) >= 0; ) {
            String s = line.substring(0, i);
            line.delete(0, i + 1);
            said(Tyres.unframe(s));
        }
        if (line.length() > 2048) line.setLength(0); // Not our adapter.
    }

    private void said(String[] f) {
        if (f == null || f.length < 2 || port == null) return;
        heardAt = SystemClock.elapsedRealtime();
        switch (f[1]) {
            case "ID": case "HB": case "ADV": case "ACK": case "PONG": break;
            default: return;
        }
        if (!connected) {
            connected = true;
            configure();
            changed.run();
        } else if (f[1].equals("HB") && f.length >= 5 && f[4].equals("0")) configure(); // It has restarted and knows nothing.
        Tyres.Heard h = Tyres.heard(f);
        if (h != null) heard.accept(h);
    }

    private final BroadcastReceiver plugs = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) {
            if (!UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) { lookNow(); return; }
            UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (d != null && d.equals(device)) close();
        }
    };
}
