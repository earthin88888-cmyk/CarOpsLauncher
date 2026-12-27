package io.github.homelouis.carops;

import android.app.Activity;
import android.os.Bundle;

import java.util.function.IntConsumer;

/** Invisible. Android numbers tasks in order, so one of these before and one after opening maps tells us the map's number. */
public class TaskProbe extends Activity {
    static IntConsumer found; // Used once.

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        IntConsumer f = found;
        found = null;
        finish();
        if (f != null) f.accept(getTaskId());
    }
}
