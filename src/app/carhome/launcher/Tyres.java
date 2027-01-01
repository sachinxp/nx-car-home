package app.carhome.launcher;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * The rules behind the tyre tile: what a sensor sends, what the USB adapter says, and when to warn.
 * Brought over from NX TPMS (MIT licence). Plain Java with no Android in it, so TyresTest can check it on a computer.
 */
final class Tyres {
    private Tyres() {}

    static final int SPARE = 4, COUNT = 5;
    static final String[] NAME = {"Front left", "Front right", "Rear left", "Rear right", "Spare"};
    /** What an NX TPMS settings backup calls them. */
    static final String[] KEY = {"FRONT_LEFT", "FRONT_RIGHT", "REAR_LEFT", "REAR_RIGHT", "SPARE"};

    /** -1 when it is not a tyre. */
    static int index(String[] names, String name) {
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
        return -1;
    }

    // ---- What a sensor sends ----
    /** Where the figures are in the sensor's own data, which Android gives without the two bytes of the maker's number. */
    static final class Format {
        int length = 23, pressure = 21, temp = 22, minus = 110;
        float scale = 1;
    }

    /** Pressure in psi and temperature in °C, or null if this is not a tyre sensor's data. */
    static float[] read(byte[] data, Format f) {
        if (data == null || f.pressure < 0 || f.temp < 0 || data.length < f.length || data.length <= Math.max(f.pressure, f.temp)) return null;
        return new float[] {(data[f.pressure] & 0xFF) * f.scale, (data[f.temp] & 0xFF) - f.minus};
    }

    /** Many Bluetooth beacons send data just as long as a tyre sensor's. This leaves most of them out of the list to choose from. */
    static boolean likely(float[] r) { return r != null && r[0] <= 150 && r[1] >= -40 && r[1] <= 125; }

    // ---- When to warn ----
    static final class Rules {
        /** psi, psi and °C. */
        int low = 25, high = 45, hot = 80;
        /** Minutes without a word from a sensor until its figure counts as old, and until it counts as lost. */
        int late = 7, lost = 10;
        int snooze = 5;
    }

    enum State {
        NONE, WAITING, OK, LATE, LOST, LOW, HIGH, HOT;
        boolean alarm() { return this == LOW || this == HIGH || this == HOT; }
    }

    /** Times are milliseconds since the display started. seen is below 0 until the sensor is heard, and since is when listening began. */
    static State state(boolean paired, long seen, long since, long now, float psi, float temp, Rules r) {
        if (!paired) return State.NONE;
        long quiet = now - (seen < 0 ? since : seen);
        if (quiet >= r.lost * 60000L) return State.LOST;
        if (seen < 0) return State.WAITING;
        if (psi < r.low) return State.LOW;
        if (psi > r.high) return State.HIGH;
        if (temp > r.hot) return State.HOT;
        return quiet >= r.late * 60000L ? State.LATE : State.OK;
    }

    // ---- Words ----
    static String problem(State s) {
        switch (s) {
            case LOW: return "too low";
            case HIGH: return "too high";
            case HOT: return "too hot";
            case LOST: return "no signal";
            default: return "";
        }
    }

    /** One line about all of them, the most important thing first. */
    static String summary(State[] s) {
        int alarms = 0, lost = 0, late = 0, waiting = 0, paired = 0, a = 0, l = 0, o = 0;
        for (int i = s.length - 1; i >= 0; i--) { // Backwards, so the first tyre is the one that is named.
            if (s[i] != State.NONE) paired++;
            if (s[i].alarm()) { alarms++; a = i; }
            if (s[i] == State.LOST) { lost++; l = i; }
            if (s[i] == State.LATE) { late++; o = i; }
            if (s[i] == State.WAITING) waiting++;
        }
        if (paired == 0) return "Tap to add sensors";
        if (alarms > 0) return alarms > 1 ? alarms + " tyres need a check" : NAME[a] + " " + problem(s[a]);
        if (lost > 0) return lost > 1 ? "No signal from " + lost : NAME[l] + ": no signal";
        if (waiting > 0) return waiting == paired ? "Waiting for sensors" : "Waiting for " + waiting + " more";
        if (late > 0) return late > 1 ? late + " tyres delayed" : NAME[o] + ": delayed";
        return "Tyres OK";
    }

    /** Said aloud once, when every sensor has been heard or the wait is over. */
    static String spoken(State[] s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length; i++) {
            if (s[i] == State.LOW) b.append(' ').append(NAME[i]).append(" pressure is low.");
            else if (s[i] == State.HIGH) b.append(' ').append(NAME[i]).append(" pressure is high.");
            else if (s[i] == State.HOT) b.append(' ').append(NAME[i]).append(" is too hot.");
            else if (s[i] == State.LOST || s[i] == State.WAITING) b.append(' ').append(NAME[i]).append(" has no signal.");
        }
        return b.length() == 0 ? "All tyres are healthy." : "Attention." + b;
    }

    static String unit(boolean bar) { return bar ? "bar" : "psi"; }

    static String pressure(float psi, boolean bar) {
        if (bar) return String.format(Locale.ROOT, "%.2f", psi * 0.0689476);
        return psi == Math.round(psi) ? String.valueOf(Math.round(psi)) : String.format(Locale.ROOT, "%.1f", psi);
    }

    static String ago(long ms) { return ms < 60000 ? Math.max(0, ms / 1000) + " s ago" : ms / 60000 + " min ago"; }

    // ---- The USB adapter: lines of text, $body*sum, where the sum is every byte of the body XORed ----
    static int sum(String body) {
        int c = 0;
        for (byte b : body.getBytes(StandardCharsets.US_ASCII)) c ^= b & 0xFF;
        return c;
    }

    static String frame(String body) { return "$" + body + "*" + String.format(Locale.ROOT, "%02X", sum(body)) + "\n"; }

    /** The fields of a good line, the first always "NX". Null for anything else, such as what the chip prints when it starts. */
    static String[] unframe(String line) {
        String s = line.trim();
        int n = s.length();
        if (n < 5 || s.charAt(0) != '$' || s.charAt(n - 3) != '*') return null;
        int sum;
        try { sum = Integer.parseInt(s.substring(n - 2), 16); } catch (NumberFormatException e) { return null; }
        String body = s.substring(1, n - 3);
        if (sum(body) != sum) return null;
        String[] f = body.split(",", -1);
        return f[0].equals("NX") ? f : null;
    }

    static String hello() { return frame("NX,HELLO,1"); }

    /** Pass on only these sensors. */
    static String follow(List<String> macs, int everyMs) { return frame("NX,CFG,F," + everyMs + ",0," + String.join(";", macs).toUpperCase(Locale.ROOT)); }

    /** Pass on every device there is, to choose a sensor from. */
    static String discover(int everyMs) { return frame("NX,CFG,D," + everyMs + ",-1,"); }

    /** One thing the adapter heard. */
    static final class Heard {
        final String mac, name;
        final int rssi;
        final byte[] data;
        Heard(String mac, String name, int rssi, byte[] data) { this.mac = mac; this.name = name; this.rssi = rssi; this.data = data; }
    }

    /** NX,ADV,mac,strength,maker,name,data. Null if it is broken. */
    static Heard heard(String[] f) {
        if (f.length < 7 || !f[1].equals("ADV") || f[6].length() % 2 != 0) return null;
        byte[] data = new byte[f[6].length() / 2];
        for (int i = 0; i < data.length; i++) {
            int hi = Character.digit(f[6].charAt(2 * i), 16), lo = Character.digit(f[6].charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            data[i] = (byte) (hi << 4 | lo);
        }
        try { return new Heard(f[2].toUpperCase(Locale.ROOT), f[5], Integer.parseInt(f[3]), data); } catch (NumberFormatException e) { return null; }
    }
}
