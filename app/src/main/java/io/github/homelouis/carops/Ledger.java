package io.github.homelouis.carops;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;

/** Integer satang and millilitres. Chronological, with odometer order within a day. */
final class Ledger {
    static final class Entry {
        final LocalDate day;
        final int km, ml;
        final long satang;
        final boolean full;
        final String note;

        Entry(LocalDate day, int km, long satang, int ml, boolean full, String note) {
            if (km <= 0 || km > 9999999 || satang <= 0 || satang > 999999999L
                    || ml < 0 || ml > 999999 || full && ml == 0) throw new IllegalArgumentException();
            this.day = day;
            this.km = km;
            this.satang = satang;
            this.ml = ml;
            this.full = full;
            this.note = note;
        }
    }

    static long amount(String input, int digits) {
        String value = input.trim().replace(',', '.');
        if (!value.matches("[0-9]{1,7}([.][0-9]{1," + digits + "})?")) throw new IllegalArgumentException();
        long n = new BigDecimal(value).movePointRight(digits).longValueExact();
        if (n <= 0) throw new IllegalArgumentException();
        return n;
    }

    final ArrayList<Entry> rows = new ArrayList<>();
    void order() {
        rows.sort(Comparator.comparing((Entry e) -> e.day).thenComparingInt(e -> e.km));
        int last = 0;
        for (Entry e : rows) {
            if (e.km < last) throw new IllegalArgumentException();
            last = e.km;
        }
    }

    static final class Totals {
        long fuel, service, distance, ml, cost;
        double efficiency() { return distance * 1000.0 / ml; }
        double perKm() { return cost / (100.0 * distance); }
    }

    Totals totals() {
        Totals t = new Totals();
        int start = -1;
        long volume = 0, spent = 0;
        for (Entry e : rows) {
            if (e.ml == 0) { t.service += e.satang; continue; }
            t.fuel += e.satang;
            if (start >= 0) { volume += e.ml; spent += e.satang; }
            if (!e.full) continue;
            if (start >= 0 && e.km > start) {
                t.distance += e.km - start;
                t.ml += volume;
                t.cost += spent;
            }
            start = e.km;
            volume = spent = 0;
        }
        return t;
    }
}
