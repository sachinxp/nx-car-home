package app.carhome.launcher;

import static app.carhome.launcher.Tyres.State.*;
import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

/** The protocol lines are the same ones NX TPMS checks its own app and its ESP32 firmware with. */
public class TyresTest {
    private static final String[] VECTORS = {
        "NX,HELLO,1|65", "NX,ID,NXTPMS-ESP32,1.0.0,1,24A160F1B2C4|51", "NX,CFG,F,1000,0,AA:BB:CC:DD:EE:01;AA:BB:CC:DD:EE:02|37", "NX,CFG,D,1500,-1,|24",
        "NX,ACK,CFG,2|03", "NX,HB,12,345,1,F|76", "NX,ADV,AA:BB:CC:DD:EE:01,-67,004C,TPMS_1,0102030405060708090A0B0C0D0E0F101112131415161718|5E", "NX,PING|2A", "NX,PONG|2C",
    };

    @Test public void framesMatchTheFirmware() {
        for (String v : VECTORS) {
            String body = v.substring(0, v.lastIndexOf('|')), sum = v.substring(v.lastIndexOf('|') + 1);
            assertEquals("$" + body + "*" + sum + "\n", Tyres.frame(body));
            assertArrayEquals(body.split(",", -1), Tyres.unframe(Tyres.frame(body)));
        }
        assertEquals("$NX,HELLO,1*65\n", Tyres.hello());
        assertEquals("$NX,CFG,F,1000,0,AA:BB:CC:DD:EE:01;AA:BB:CC:DD:EE:02*37\n", Tyres.follow(Arrays.asList("aa:bb:cc:dd:ee:01", "AA:BB:CC:DD:EE:02"), 1000));
        assertEquals("$NX,CFG,D,1500,-1,*24\n", Tyres.discover(1500));
    }

    @Test public void rubbishIsIgnored() {
        assertNull(Tyres.unframe("$NX,PING*00"));
        assertNull(Tyres.unframe("$NX,PING*ZZ"));
        assertNull(Tyres.unframe("ets Jun  8 2016 00:22:57"));
        assertNull(Tyres.unframe(""));
        assertNull(Tyres.heard("NX,ADV,AA,x,0000,,".split(",", -1)));
        assertNull(Tyres.heard("NX,ADV,AA,-1,0000,,ABC".split(",", -1)));
        assertNull(Tyres.heard("NX,HB,12,345,1,F".split(",", -1)));
        assertEquals(0, Tyres.heard("NX,ADV,AA:BB:CC:DD:EE:02,-90,0000,,".split(",", -1)).data.length);
    }

    @Test public void readsWhatASensorSends() {
        Tyres.Heard h = Tyres.heard(Tyres.unframe("$NX,ADV,AA:BB:CC:DD:EE:01,-67,004C,TPMS_1,0102030405060708090A0B0C0D0E0F101112131415161718*5E"));
        assertEquals("AA:BB:CC:DD:EE:01", h.mac);
        assertEquals(-67, h.rssi);
        assertEquals("TPMS_1", h.name);
        assertEquals(24, h.data.length);
        byte[] d = new byte[23];
        d[21] = 32;
        d[22] = (byte) (31 + 110);
        assertArrayEquals(new float[] {32, 31}, Tyres.read(d, new Tyres.Format()), 0);
        d[21] = (byte) 200; // Above 127 a byte is negative in Java.
        assertEquals(200, Tyres.read(d, new Tyres.Format())[0], 0);
        assertNull(Tyres.read(new byte[22], new Tyres.Format()));
        assertNull(Tyres.read(null, new Tyres.Format()));
        assertFalse(Tyres.likely(new float[] {32, -110}));
        assertTrue(Tyres.likely(new float[] {32, 31}));
    }

    private static Tyres.State state(long seen, long now, float psi, float temp) { return Tyres.state(true, seen, 0, now, psi, temp, new Tyres.Rules()); }

    @Test public void warnsAtTheLimits() {
        long m = 60000;
        assertEquals(NONE, Tyres.state(false, -1, 0, 99 * m, 0, 0, new Tyres.Rules()));
        assertEquals(WAITING, state(-1, 9 * m, 0, 0));
        assertEquals(LOST, state(-1, 10 * m, 0, 0));
        assertEquals(OK, state(0, m, 25, 30));
        assertEquals(LOW, state(0, m, 24.9f, 30));
        assertEquals(OK, state(0, m, 45, 80));
        assertEquals(HIGH, state(0, m, 45.1f, 30));
        assertEquals(HOT, state(0, m, 32, 81));
        assertEquals(LATE, state(0, 7 * m, 32, 30));
        assertEquals("An old low reading is still low", LOW, state(0, 8 * m, 20, 30));
        assertEquals(LOST, state(0, 10 * m, 20, 30));
    }

    @Test public void saysTheWorstFirst() {
        assertEquals("Tap to add sensors", Tyres.summary(new Tyres.State[] {NONE, NONE, NONE, NONE, NONE}));
        assertEquals("Tyres OK", Tyres.summary(new Tyres.State[] {OK, OK, OK, OK, NONE}));
        assertEquals("Waiting for sensors", Tyres.summary(new Tyres.State[] {WAITING, WAITING, WAITING, WAITING, NONE}));
        assertEquals("Waiting for 1 more", Tyres.summary(new Tyres.State[] {OK, WAITING, OK, OK, OK}));
        assertEquals("Rear left too low", Tyres.summary(new Tyres.State[] {LOST, OK, LOW, OK, OK}));
        assertEquals("2 tyres need a check", Tyres.summary(new Tyres.State[] {LOW, OK, HOT, OK, OK}));
        assertEquals("Front left: no signal", Tyres.summary(new Tyres.State[] {LOST, LATE, OK, OK, OK}));
        assertEquals("Front right: delayed", Tyres.summary(new Tyres.State[] {OK, LATE, OK, OK, OK}));
        assertEquals("All tyres are healthy.", Tyres.spoken(new Tyres.State[] {OK, OK, LATE, OK, NONE}));
        assertEquals("Attention. Front right pressure is low. Spare has no signal.", Tyres.spoken(new Tyres.State[] {OK, LOW, OK, OK, WAITING}));
    }

    @Test public void figures() {
        assertEquals("32", Tyres.pressure(32, false));
        assertEquals("32.5", Tyres.pressure(32.5f, false));
        assertEquals("2.21", Tyres.pressure(32, true));
        assertEquals("12 s ago", Tyres.ago(12400));
        assertEquals("3 min ago", Tyres.ago(200000));
    }
}
