package io.github.homelouis.carops;

import java.time.LocalDate;

public class LedgerTest {
    static Ledger.Entry entry(int day, int km, long satang, int ml, boolean full) {
        return new Ledger.Entry(LocalDate.of(2026, 12, day), km, satang, ml, full, "");
    }
    public static void main(String[] args) {
        Ledger b = new Ledger();
        assert b.totals().distance == 0;
        b.rows.add(entry(1, 220000, 120000, 40000, true));
        b.rows.add(entry(3, 220250, 32000, 10000, false));
        assert b.totals().distance == 0;
        b.rows.add(entry(2, 220150, 90000, 0, false));
        b.rows.add(entry(4, 220500, 96000, 30000, true));
        b.rows.add(entry(5, 220600, 16000, 5000, false));
        b.order();
        Ledger.Totals t = b.totals();
        assert t.distance == 500 && t.efficiency() == 12.5 && t.perKm() == 2.56;
        assert t.service == 90000 && t.fuel == 264000 && t.ml == 40000;
        assert Ledger.amount("123.45", 2) == 12345;
        assert Ledger.amount("10,005", 3) == 10005;
        for (String s : new String[]{"", "0", "-1", "NaN", "1.111", "1e3"}) {
            try { Ledger.amount(s, 2); throw new AssertionError(s); } catch (IllegalArgumentException expected) {}
        }
        b.rows.add(entry(6, 219999, 5000, 0, false));
        try { b.order(); throw new AssertionError(); } catch (IllegalArgumentException expected) {}
        System.out.println("Ledger tests passed");
    }
}
