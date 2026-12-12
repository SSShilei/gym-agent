package com.shilei.gym.scan;

/** Decode one high-contrast scanline. Match the four run widths per digit and both guards. */
final class Ean {
    private Ean() {}
    private static final String[] WIDTHS = {"3211","2221","2122","1411","1132","1231","1114","1312","1213","3112"};
    private static final String[] PARITY = {"LLLLLL","LLGLGG","LLGGLG","LLGGGL","LGLLGG",
            "LGGLLG","LGGGLL","LGLGLG","LGLGGL","LGGLGL"};

    static String read(int[] pixels) {
        int min = 255, max = 0;
        for (int value : pixels) { min = Math.min(value, min); max = Math.max(value, max); }
        if (max - min < 48) return null;
        int threshold = (min + max) / 2;
        int[] runs = new int[pixels.length + 1];
        int n = 0;
        for (int value : pixels) {
            boolean dark = value < threshold;
            if (dark != ((n & 1) != 0)) n++;
            runs[n]++;
        }
        for (int start = 1; start + 43 <= n; start += 2) {
            if (runs[start - 1] < runs[start] * 3) continue;
            for (int count : new int[]{6,4}) {
                if (start + 11 + count * 8 > n) continue;
                String found = parse(runs, start, count);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String parse(int[] runs, int start, int count) {
        int mid = start + 3 + 4 * count;
        int end = mid + 5 + 4 * count;
        int length = 0;
        for (int i = start; i < end + 3; i++) length += runs[i];
        double unit = length / (double) (11 + 14 * count);
        if (unit < 1 || runs[end+3] < unit * 3) return null;
        for (int i = start; i < end + 3; i++) {
            if (i >= start + 3 && i < mid || i >= mid + 5 && i < end) continue;
            if (Math.abs(runs[i] / unit - 1) > .66) return null;
        }
        StringBuilder digits = new StringBuilder(), parity = new StringBuilder();
        for (int i = 0; i < count * 2; i++) {
            int first = start + 3 + i * 4 + (i >= count ? 5 : 0);
            int total = runs[first] + runs[first+1] + runs[first+2] + runs[first+3];
            if (Math.abs(total / unit - 7) > 2) return null;
            double best = 1.2;
            int match = -1;
            for (int j = 0; j < (count == 6 && i < count ? 20 : 10); j++) {
                double diff = 0;
                for (int k = 0; k < 4; k++) {
                    double error = runs[first + k] * 7.0 / total - (WIDTHS[j % 10].charAt(j < 10 ? k : 3 - k) - '0');
                    diff += error * error;
                }
                if (diff < best) { match = j; best = diff; }
            }
            if (match < 0) return null;
            digits.append(match % 10);
            if (i < count) parity.append(match < 10 ? 'L' : 'G');
        }
        if (count == 6) {
            int leading = java.util.Arrays.asList(PARITY).indexOf(parity.toString());
            if (leading < 0) return null;
            digits.insert(0, leading);
        }
        int sum = 0;
        for (int i = digits.length() - 1, j = 0; i >= 0; i--, j++)
            sum += (digits.charAt(i) - '0') * ((j & 1) == 0 ? 1 : 3);
        return sum % 10 == 0 ? digits.toString() : null;
    }
}
