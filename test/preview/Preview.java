package app.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;

/** Draws the real home screen code at any screen size: Preview <folder>. Fails when a word does not fit. */
public class Preview {
    static File out;
    static boolean bad;

    static void base() {
        Context.P.m.clear();
        Context.P.m.put("set up", true);
        int hour = java.time.LocalTime.now().getHour();
        Context.P.m.put("day", hour >= 7 && hour < 18);
        Context.P.m.put("light", false);
        Logic.units = Logic.METRIC;
        Fuel.here = true;
        Fuel.m = new HashMap<>();
        long now = System.currentTimeMillis();
        Object[] f = {"currency", "$", "as_of", now, "litres_left", 24.5, "litres_known", 1, "kmpl", 15.8, "month_fuel", 1280.0, "last_fill", now - 3 * 86400000L, "service_km_left", 2400.0,
            "service_title", "Engine oil", "service_status", "OK", "doc_title", "Insurance", "doc_status", "DUE_SOON", "doc_days_left", 12};
        for (int i = 0; i < f.length; i += 2) Fuel.m.put((String) f[i], f[i + 1]);
        Media.on = true;
        DriveService.trip = new Logic.Trip();
        DriveService.log = new Logic.DriveLog();
        DriveService.kmh = 0;
        weather(21, 0, 5000, 62, false);
        Home.on = true; Home.way = Home.LIST;
        Tpms.none();
        four();
        Auto.on = Auto.here = Auto.live = Install.busy = Install.newest = false; Install.percent = -1; Install.app = ""; Auto.app = Auto.APP;
    }

    /** A good set of tyres, with the spare. */
    static void four() { Tpms.tyre(0, 32, 31, 4); Tpms.tyre(1, 32, 33, 12); Tpms.tyre(2, 31, 29, 7); Tpms.tyre(3, 32, 30, 2); Tpms.tyre(4, 36, 27, 41); }

    static void sensors() { Tpms.near("AC:15:85:0B:22:01", "TPMS1_0B2201", 32, 33); Tpms.near("AC:15:85:0B:22:03", "TPMS3_0B2203", 32, 30); Tpms.near("AC:15:85:0B:22:A7", null, 29, 28); }

    static void cng(double kg) { Fuel.m.put("fuel_unit", "kg"); Fuel.m.put("litres_left", kg); Fuel.m.put("tank_litres", 9.0); Fuel.m.put("kmpl", 26.4); }

    static void weather(double temp, int code, double see, int aqi, boolean india) {
        Weather w = new Weather();
        w.at = System.currentTimeMillis();
        w.temp = temp; w.aqi = aqi; w.india = india;
        w.sky = Logic.sky(temp, code, see, 10, true, new double[] {0, 0, 0, 0, 0}, new int[] {0, 0, 0, 0, 0});
        w.hours = new String[][] {{Logic.hour(9), "sun", Logic.deg(22), "Clear"}, {Logic.hour(10), "cloud", Logic.deg(23), "Some cloud"}, {Logic.hour(11), "rain", Logic.deg(22), "Rain 60%"}, {Logic.hour(12), "storm", Logic.deg(20), "Rain 100%"}, {Logic.hour(13), "fog", Logic.deg(19), "Fog"}, {Logic.hour(14), "moon", Logic.deg(18), "Clear"}};
        Weather.W = w;
    }

    static void drive(double kmh, double km) {
        for (int i = 0; i < 1500; i++) DriveService.trip.update(i * 1000L, kmh, km / 1500);
        DriveService.kmh = kmh;
    }

    static View find(View v, String name) {
        if (v.vis != View.VISIBLE) return null;
        if (v.desc != null && v.click != null && v.desc.startsWith(name)) return v;
        if (v instanceof ViewGroup) for (View c : ((ViewGroup) v).ch) { View f = find(c, name); if (f != null) return f; }
        return null;
    }

    static void turn(android.app.Activity a, int w, int h) throws Exception {
        for (int i = 0; i < 4; i++) {
            a.content.layout(0, 0, w, h);
            Thread.sleep(25);
            for (Runnable r; (r = Handler.Q.poll()) != null; ) r.run();
        }
        a.content.layout(0, 0, w, h);
    }

    static void scrollDown(View v) {
        if (!(v instanceof ViewGroup)) return;
        for (View c : ((ViewGroup) v).ch) { if (v instanceof android.widget.ScrollView) c.y = Math.min(0, v.h - c.h); scrollDown(c); }
    }

    /** Draw the end of a long page, not its start. */
    static boolean below;

    static void shot(String name, int w, int h, String... taps) throws Exception {
        TextView.CUT.clear();
        HomeActivity a = new HomeActivity();
        a.onCreate(null);
        turn(a, w, h);
        a.onResume();
        turn(a, w, h);
        for (String t : taps) {
            View v = find(a.content, t);
            if (v == null) throw new IllegalStateException(name + ": no button " + t);
            v.click.onClick(v);
            turn(a, w, h);
        }
        if (below) scrollDown(a.content);
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        a.content.paint(new Canvas(i.createGraphics()));
        javax.imageio.ImageIO.write(i, "png", new File(out, name + ".png"));
        if (!TextView.CUT.isEmpty()) { bad = true; System.out.println(name + " does not fit: " + TextView.CUT); }
        a.onPause();
    }

    /** Preview <folder> <part> <parts>: a part of the sizes, so several can run at once. */
    public static void main(String[] s) {
        try { all(s); } catch (Throwable e) { e.printStackTrace(); System.exit(2); }
    }

    static void all(String[] s) throws Exception {
        out = new File(s[0]);
        out.mkdirs();
        int[][] sizes = {{800, 432}, {1024, 552}, {1024, 600}, {1280, 660}, {1280, 752}, {1920, 660}, {1920, 1020}, {2000, 1140}, {1280, 432}, {2560, 1380}, {768, 964}, {1080, 1860}, {1200, 1870}, {600, 976}, {960, 960}};
        int part = Integer.parseInt(s[1]), parts = Integer.parseInt(s[2]);
        for (int k = part; k < sizes.length; k += parts) {
            int[] z = sizes[k];
            String n = z[0] + "x" + z[1];
            base(); shot(n + "-home", z[0], z[1]);
            for (String sheet : new String[] {"All apps", "Air quality", "Choose your car", "Tyre pressure"}) { base(); shot(n + "-" + sheet.toLowerCase().replace(' ', '-'), z[0], z[1], sheet); }
            base(); Fuel.here = false; drive(94, 38.4); Context.P.m.put("limit", 90); Logic.units = Logic.METRIC; shot(n + "-driving", z[0], z[1]);
            base(); Context.P.m.remove("set up"); Media.on = false; Context.P.m.put("nogps", true); Weather.W = null; Home.on = false; Context.P.m.put("home asked", true); shot(n + "-first-start", z[0], z[1]);
            for (int way = 0; way < 3; way++) { base(); Context.P.m.remove("set up"); Home.on = false; Home.way = way; Context.P.m.put("light", way == 1); shot(n + "-home-popup-" + way, z[0], z[1]); }
            base(); shot(n + "-about", z[0], z[1], "All apps", "Settings", "About and privacy, Open");
            base(); Tpms.on = false; Auto.on = true; shot(n + "-auto-new", z[0], z[1]);
            base(); Tpms.on = false; Auto.on = Auto.here = Auto.live = true; shot(n + "-auto-on", z[0], z[1]);
            base(); Tpms.on = false; Auto.on = Auto.here = true; Auto.app = "z/z"; shot(n + "-auto-other", z[0], z[1], "ZLink");
            base(); Auto.on = Auto.here = true; shot(n + "-auto-page-tyres", z[0], z[1], "All apps", "Settings", "Android Auto, On");
            base(); Tpms.on = false; shot(n + "-auto-page", z[0], z[1], "All apps", "Settings", "Android Auto, Set up");
            base(); Tpms.on = false; Auto.on = true; Install.app = Auto.APP; Install.percent = 100; shot(n + "-auto-loading", z[0], z[1]);
            base(); Tpms.on = false; Auto.on = Install.busy = true; shot(n + "-auto-installing", z[0], z[1], "All apps", "Settings", "Android Auto, On");
            base(); below = true; shot(n + "-update", z[0], z[1], "All apps", "Settings");
            base(); Install.newest = true; shot(n + "-up-to-date", z[0], z[1], "All apps", "Settings"); below = false;
            base(); Tpms.on = false; shot(n + "-map", z[0], z[1]); base(); Tpms.on = false; shot(n + "-work", z[0], z[1], "Work");
            base(); Tpms.tyre(1, 21, 33, 3); shot(n + "-tyre-low", z[0], z[1]); base(); Tpms.tyre(1, 21, 33, 3); shot(n + "-tyre-low-page", z[0], z[1], "Tyre pressure");
            base(); Tpms.tyre(1, 32, 30, 500); shot(n + "-tyre-late", z[0], z[1]); base(); Tpms.tyre(1, 32, 30, 700); shot(n + "-tyre-lost", z[0], z[1]);
            base(); Tpms.none(); shot(n + "-tyres-none", z[0], z[1]); base(); Tpms.none(); shot(n + "-tyres-new", z[0], z[1], "Tyre pressure");
            base(); Tpms.bar = true; Logic.units = Logic.US; Context.P.m.put("units", Logic.US); Tpms.tyre(0, 20.5, 31, 3); Tpms.tyre(1, 50, 33, 3); Tpms.tyre(2, 30, 90, 500); Tpms.tyre(3, 31, 104, 3); Tpms.tyre(4, 0, 0, -1); shot(n + "-tyres-worst", z[0], z[1], "Tyre pressure");
            base(); sensors(); shot(n + "-tyre-sensors", z[0], z[1], "Tyre pressure", "Front right"); base(); Tpms.none(); Tpms.asks = true; sensors(); shot(n + "-tyre-sensors-new", z[0], z[1], "Tyre pressure", "Front right");
            base(); shot(n + "-tyre-settings", z[0], z[1], "Tyre pressure", "Settings"); base(); below = true; shot(n + "-tyre-settings-end", z[0], z[1], "Tyre pressure", "Settings"); below = false;
            for (String why : new String[] {"No Bluetooth here. Plug in the USB adapter", "Switch on location, or Bluetooth hears nothing"}) { base(); Tpms.from = why; shot(n + "-tyres-" + why.substring(0, 2).toLowerCase(), z[0], z[1], "Tyre pressure"); }
            base(); shot(n + "-voice", z[0], z[1], "All apps", "Settings", "Welcome voice, Off");
        }
        if (part == 0) looks();
        System.exit(bad ? 1 : 0);
    }

    /** Turning the display while the app runs must give the same picture as starting it that way. */
    static void turned() throws Exception {
        base();
        HomeActivity a = new HomeActivity();
        a.onCreate(null);
        turn(a, 1280, 660);
        a.onResume();
        for (int[] z : new int[][] {{768, 964}, {1024, 552}, {1280, 660}}) {
            turn(a, z[0], z[1]);
            Logic.Grid g = new Logic.Grid(z[0], z[1]);
            View mute = find(a.content, "Mute");
            if (mute == null || Math.abs(mute.w - g.at[Logic.MUTE][2] * g.scale) > 2) { bad = true; System.out.println("Not laid out again at " + z[0] + "x" + z[1]); }
        }
    }

    static void check(boolean ok, String what) { if (!ok) { bad = true; System.out.println(what); } }

    static HomeActivity open(int w, int h) throws Exception { HomeActivity a = new HomeActivity(); a.onCreate(null); turn(a, w, h); a.onResume(); turn(a, w, h); return a; }

    static void tap(HomeActivity a, String label) throws Exception { View v = find(a.content, label); v.click.onClick(v); turn(a, 1280, 660); }

    /** The question about the home screen: asked once, kept while the display turns, and never when there is no need. */
    static void question() throws Exception {
        String yes = "Yes, use NX Car Home";
        base(); check(find(open(1280, 660).content, yes) == null, "Asked although it is the home screen");
        Home.on = false;
        HomeActivity a = open(1280, 660);
        check(find(a.content, yes) != null, "Not asked");
        turn(a, 768, 964);
        check(find(a.content, yes) != null, "Question lost when turned");
        turn(a, 1280, 660);
        tap(a, "Not now");
        check(find(a.content, yes) == null, "Not closed");
        check(find(open(1280, 660).content, yes) == null, "Asked twice");
        tap(a, "All apps"); tap(a, "Settings"); tap(a, "Home screen, Choose");
        check(find(a.content, yes) != null, "Not asked from Settings");
        Home.asks = 0; tap(a, yes);
        check(Home.asks == 1 && find(a.content, yes) == null, "Yes doesn't ask Android");
        base(); Home.on = false; a = open(1280, 660); Home.on = true; a.onPause(); a.onResume();
        check(find(a.content, yes) == null, "Question stays after it became the home screen");
        base(); Home.on = false; drive(46, 12.3);
        check(find(open(1280, 660).content, yes) == null, "Asked while driving");
    }

    /** Tapping through the tyre pages does what it says. */
    static void tyres() throws Exception {
        base();
        HomeActivity a = open(1280, 660);
        check(find(a.content, "Snooze") == null, "Snooze shown without an alarm");
        Tpms.tyre(2, 20, 30, 1); Tpms.onChange.run();
        tap(a, "Snooze");
        check(!Tpms.ringing() && find(a.content, "Snooze") == null, "Snooze doesn't silence it");
        base(); Tpms.none(); sensors(); a = open(1280, 660);
        tap(a, "Tyre pressure"); tap(a, "Rear right"); tap(a, "AC:15:85:0B:22:A7");
        check("AC:15:85:0B:22:A7".equals(Tpms.tyres[3].mac) && Tpms.paired() == 1, "Sensor not chosen");
        tap(a, "Front left"); tap(a, "AC:15:85:0B:22:A7");
        check("AC:15:85:0B:22:A7".equals(Tpms.tyres[0].mac) && Tpms.tyres[3].mac == null, "Sensor not moved");
        tap(a, "Front left"); tap(a, "Alarm for this tyre, On");
        check(Tpms.tyres[0].muted, "Not muted");
        tap(a, "Sensor AC:15:85:0B:22:A7");
        check(Tpms.paired() == 0, "Sensor not removed");
        tap(a, "Back"); tap(a, "Settings"); tap(a, "Too low, less"); tap(a, "Too high, more"); tap(a, "Too hot, more"); tap(a, "No signal after, more"); tap(a, "Snooze, more");
        check(Tpms.rules.low == 24 && Tpms.rules.high == 46 && Tpms.rules.hot == 85 && Tpms.rules.lost == 11 && Tpms.rules.late == 8 && Tpms.rules.snooze == 6, "Limits not changed");
        tap(a, "Pressure unit, psi"); check(Tpms.bar, "Unit not changed");
        for (int i = 0; i < 99; i++) tap(a, "Too low, more");
        check(Tpms.rules.low < Tpms.rules.high, "The limits cross");
        tap(a, "Large tile, Tyres");
        check(!Tpms.on && find(a.content, "Open Google Maps") != null && find(a.content, "Large tile, Map") != null, "The map doesn't come back");
        tap(a, "Large tile, Map");
        check(Tpms.on && find(a.content, "Open Google Maps") == null, "The tyres don't come back");
        turn(a, 768, 964);
        check(find(a.content, "Too low, more") != null, "Tyre settings lost when turned");
    }

    static void looks() throws Exception {
        turned();
        question();
        tyres();
        base(); Context.P.m.put("light", true); Context.P.m.put("car colour", 5); shot("light", 1280, 660);
        base(); drive(46, 12.3); shot("driving", 1280, 660);
        base(); Fuel.here = false; Context.P.m.put("light", true); Context.P.m.put("car shape", 1); Context.P.m.put("car colour", 4); shot("no-fuel-log", 1280, 660);
        base(); cng(6.4); shot("cng", 1280, 660);
        for (String page : new String[] {"home", "alarm", "tyres"}) { // The pictures in the README.
            base(); Fuel.here = false; Context.P.m.put("light", !page.equals("alarm")); Context.P.m.put("car shape", 1); Context.P.m.put("car colour", 4);
            if (page.equals("alarm")) Tpms.tyre(1, 21, 33, 3);
            if (page.equals("tyres")) shot(page, 1280, 660, "Tyre pressure"); else shot(page, 1280, 660);
        }
        base(); cng(6.4); Fuel.m.put("litres_known", 0); shot("cng-upright", 720, 1280);
        base(); cng(1.5); Context.P.m.put("units", Logic.US); shot("cng-low-miles", 1024, 600);
        base(); Context.P.m.put("units", Logic.US); Fuel.m.put("litres_left", 3.0); weather(-3, 73, 5000, 250, false); Context.P.m.put("car shape", 2); shot("miles-low-snow", 1280, 660);
        base(); weather(9, 45, 150, 350, true); Fuel.m.put("currency", "₹"); Fuel.m.put("month_fuel", 123456.0); shot("india-fog", 1280, 660);
        base(); weather(9, 0, 5000, 90, true); shot("india-satisfactory", 1280, 660);
    }
}
