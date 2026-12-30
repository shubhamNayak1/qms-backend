package com.qms.module.dms.copy;

import java.nio.charset.StandardCharsets;

/** A QR code (ISO/IEC 18004) for a link: byte mode, error correction M, versions 1 to 10 (up to 213 bytes). */
public final class QrCode {

    private static final int[] ECC_PER_BLOCK = {10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS        = { 1,  1,  1,  2,  2,  4,  4,  4,  5,  5};

    private final int version, size;
    private final boolean[][] dark, fixed;   // [row][column]

    /** true = dark square, without the white border. */
    public static boolean[][] of(String text) {
        return new QrCode(text.getBytes(StandardCharsets.UTF_8)).dark;
    }

    private QrCode(byte[] data) {
        int v = 1;
        while (v <= 10 && 4 + (v < 10 ? 8 : 16) + data.length * 8 > dataBytes(v) * 8) v++;
        if (v > 10) throw new IllegalArgumentException("Text is too long for a QR code");
        version = v;
        size = 17 + 4 * v;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
        patterns();
        place(withCorrection(encode(data)));
        int best = 0, lowest = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            mask(m); format(m);
            int p = penalty();
            if (p < lowest) { lowest = p; best = m; }
            mask(m);   // undo
        }
        mask(best); format(best);
    }

    // ── Data ─────────────────────────────────────────────────

    private static int rawBytes(int v) {
        int bits = (16 * v + 128) * v + 64;
        if (v >= 2) { int a = v / 7 + 2; bits -= (25 * a - 10) * a - 55; }
        if (v >= 7) bits -= 36;
        return bits / 8;
    }

    private static int dataBytes(int v) { return rawBytes(v) - ECC_PER_BLOCK[v - 1] * BLOCKS[v - 1]; }

    private byte[] encode(byte[] data) {
        byte[] out = new byte[dataBytes(version)];
        int at = put(out, 0, 4, 4);                                // byte mode
        at = put(out, at, data.length, version < 10 ? 8 : 16);
        for (byte b : data) at = put(out, at, b & 0xFF, 8);
        int pad = (Math.min(out.length * 8, at + 4) + 7) / 8;      // end mark, then fill
        for (int i = 0; pad + i < out.length; i++) out[pad + i] = (byte) (i % 2 == 0 ? 0xEC : 0x11);
        return out;
    }

    private static int put(byte[] out, int at, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, at++) if ((value >> i & 1) == 1) out[at / 8] |= (byte) (0x80 >> at % 8);
        return at;
    }

    private byte[] withCorrection(byte[] data) {
        int blocks = BLOCKS[version - 1], ecc = ECC_PER_BLOCK[version - 1], raw = rawBytes(version);
        int shortData = raw / blocks - ecc, longFrom = blocks - raw % blocks;
        byte[] generator = generator(ecc);
        byte[][] d = new byte[blocks][], e = new byte[blocks][];
        for (int b = 0, k = 0; b < blocks; b++) {
            d[b] = java.util.Arrays.copyOfRange(data, k, k += shortData + (b < longFrom ? 0 : 1));
            e[b] = remainder(d[b], generator);
        }
        byte[] out = new byte[raw];
        int k = 0;
        for (int i = 0; i <= shortData; i++) for (byte[] x : d) if (i < x.length) out[k++] = x[i];
        for (int i = 0; i < ecc; i++) for (byte[] x : e) out[k++] = x[i];
        return out;
    }

    // ── Reed-Solomon over GF(256) ────────────────────────────

    private static int times(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) { z = z << 1 ^ (z >>> 7) * 0x11D; z ^= (y >>> i & 1) * x; }
        return z;
    }

    private static byte[] generator(int degree) {
        byte[] g = new byte[degree];
        g[degree - 1] = 1;
        for (int i = 0, root = 1; i < degree; i++, root = times(root, 2)) {
            for (int j = 0; j < degree; j++) {
                g[j] = (byte) times(g[j] & 0xFF, root);
                if (j + 1 < degree) g[j] ^= g[j + 1];
            }
        }
        return g;
    }

    private static byte[] remainder(byte[] data, byte[] g) {
        byte[] r = new byte[g.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= (byte) times(g[i] & 0xFF, f);
        }
        return r;
    }

    // ── Drawing ──────────────────────────────────────────────

    private void set(int row, int col, boolean on) { dark[row][col] = on; fixed[row][col] = true; }

    private void patterns() {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3); finder(3, size - 4); finder(size - 4, 3);
        if (version > 1) {
            int n = version / 7 + 2, step = (version * 8 + n * 3 + 5) / (n * 4 - 4) * 2;
            int[] pos = new int[n];
            pos[0] = 6;
            for (int i = n - 1, p = size - 7; i >= 1; i--, p -= step) pos[i] = p;
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
                if (i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0) continue;
                for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++)
                    set(pos[i] + y, pos[j] + x, Math.max(Math.abs(x), Math.abs(y)) != 1);
            }
        }
        format(0);   // reserves the squares
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = rem << 1 ^ (rem >>> 11) * 0x1F25;
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean on = (bits >>> i & 1) == 1;
                set(size - 11 + i % 3, i / 3, on); set(i / 3, size - 11 + i % 3, on);
            }
        }
    }

    private void finder(int row, int col) {
        for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
            int r = row + y, c = col + x, d = Math.max(Math.abs(x), Math.abs(y));
            if (r >= 0 && r < size && c >= 0 && c < size) set(r, c, d != 2 && d != 4);
        }
    }

    private void format(int mask) {
        int data = mask, rem = mask;                                // level M is 00
        for (int i = 0; i < 10; i++) rem = rem << 1 ^ (rem >>> 9) * 0x537;
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean on = (bits >>> i & 1) == 1;
            if (i < 6) set(i, 8, on); else if (i < 8) set(i + 1, 8, on);
            else if (i == 8) set(8, 7, on); else set(8, 14 - i, on);
            if (i < 8) set(8, size - 1 - i, on); else set(size - 15 + i, 8, on);
        }
        set(size - 8, 8, true);
    }

    private void place(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int v = 0; v < size; v++) for (int j = 0; j < 2; j++) {
                int col = right - j, row = (right + 1 & 2) == 0 ? size - 1 - v : v;
                if (!fixed[row][col] && i < data.length * 8) {
                    dark[row][col] = (data[i / 8] >>> 7 - i % 8 & 1) == 1;
                    i++;
                }
            }
        }
    }

    private void mask(int m) {
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            if (!fixed[y][x]) dark[y][x] ^= switch (m) {
                case 0 -> (x + y) % 2 == 0;
                case 1 -> y % 2 == 0;
                case 2 -> x % 3 == 0;
                case 3 -> (x + y) % 3 == 0;
                case 4 -> (x / 3 + y / 2) % 2 == 0;
                case 5 -> x * y % 2 + x * y % 3 == 0;
                case 6 -> (x * y % 2 + x * y % 3) % 2 == 0;
                default -> ((x + y) % 2 + x * y % 3) % 2 == 0;
            };
        }
    }

    private int penalty() {
        int sum = 0, on = 0;
        for (int a = 0; a < size; a++) {
            for (int way = 0; way < 2; way++) {
                int run = 0, last = 0;
                boolean colour = false;
                for (int b = 0; b < size; b++) {
                    boolean now = way == 0 ? dark[a][b] : dark[b][a];
                    if (b > 0 && now == colour) { if (++run == 5) sum += 3; else if (run > 5) sum++; } else { run = 1; colour = now; }
                    last = (last << 1 | (now ? 1 : 0)) & 0x7FF;
                    if (b >= 10 && (last == 0b10111010000 || last == 0b00001011101)) sum += 40;
                }
            }
            for (int b = 0; b < size; b++) {
                if (dark[a][b]) on++;
                if (a > 0 && b > 0 && dark[a][b] == dark[a - 1][b] && dark[a][b] == dark[a][b - 1] && dark[a][b] == dark[a - 1][b - 1]) sum += 3;
            }
        }
        return sum + Math.abs(on * 20 - size * size * 10) / (size * size) * 10;
    }
}
