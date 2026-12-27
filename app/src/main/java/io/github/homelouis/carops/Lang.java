package io.github.homelouis.carops;

import android.content.res.Resources;

import java.util.Locale;

/** Texts follow the system language: Thai when it is Thai, English for everything else. */
final class Lang {
    static boolean thai() { return Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage().equals("th"); }
    static String t(String thai, String english) { return thai() ? thai : english; }
    static Locale locale() { return thai() ? new Locale("th", "TH") : Locale.ENGLISH; }

    private Lang() {}
}
