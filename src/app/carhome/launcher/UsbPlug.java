package app.carhome.launcher;

import android.app.Activity;
import android.os.Bundle;

/**
 * Android opens this when the ESP32 adapter is plugged in. It shows nothing. It is here because Android only remembers
 * "always allow this USB device" for an app that says it wants to be opened for it, and it keeps the map in front.
 */
public class UsbPlug extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Tpms.plugged(this);
        finish();
    }
}
