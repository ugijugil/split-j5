package id.petaj5;

/** Waktu penyegaran layar J5, diisi MainActivity selama peta terlihat. */
final class Vsync {
    static volatile long last, period = 16_666_667;
    private static final long MARGIN = 4_000_000;     // waktu yang dibutuhkan sistem untuk menyusun layar

    /** Penyegaran berikutnya yang masih terkejar pada saat now, dan sesudah prev supaya dua gambar tidak saling menimpa. */
    static long next(long now, long prev) {
        long v = last, p = period;
        if (now - v > 1_000_000_000L || v > now + p) return now;     // tidak ada acuan yang segar
        long t = v + Math.max(0, (now + MARGIN - v + p - 1) / p) * p;
        return t < prev + p / 2 && prev + p < now + 3 * p ? prev + p : t;
    }
}
