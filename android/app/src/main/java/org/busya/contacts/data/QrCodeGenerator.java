package org.busya.contacts.data;

import android.graphics.Bitmap;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Pure-Java ISO/IEC 18004 QR Code Generator (Versions 1..20, Byte mode UTF-8, EC Level L).
 * Zero external dependencies, 100% offline.
 */
public class QrCodeGenerator {

    // Total codewords (data + EC) for Versions 1..20
    private static final int[] TOTAL_CODEWORDS = {
            0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346,
            404, 466, 532, 581, 655, 733, 815, 901, 991, 1085
    };
    // EC codewords per block for EC Level L (Versions 1..20)
    private static final int[] EC_PER_BLOCK = {
            0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18,
            20, 24, 26, 30, 22, 24, 28, 30, 28, 28
    };
    // Number of error-correction blocks for EC Level L (Versions 1..20)
    private static final int[] NUM_BLOCKS = {
            0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4,
            4, 4, 4, 4, 6, 6, 6, 6, 7, 8
    };

    private static final int[][] ALIGNMENT_CENTERS = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50},
            {6, 30, 54}, {6, 32, 58}, {6, 34, 62}, {6, 26, 46, 66},
            {6, 26, 48, 70}, {6, 26, 50, 74}, {6, 30, 54, 78},
            {6, 30, 56, 82}, {6, 30, 58, 86}, {6, 34, 62, 90}
    };

    private static final int MAX_QR_BYTES = 850;

    public static Bitmap generateBitmap(String text, int pixelSize, int darkColor, int lightColor) {
        String safeText = truncateForQrSafe(text != null ? text : "", MAX_QR_BYTES);
        byte[] utf8 = safeText.getBytes(StandardCharsets.UTF_8);

        int version = chooseVersion(utf8.length);
        boolean[][] modules = encodeMatrix(utf8, version);
        int size = modules.length;
        int quiet = 4;
        int fullModules = size + quiet * 2;
        int scale = Math.max(2, pixelSize / fullModules);
        int outDim = fullModules * scale;

        int[] pixels = new int[outDim * outDim];
        Arrays.fill(pixels, lightColor);

        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (modules[r][c]) {
                    int startY = (r + quiet) * scale;
                    int startX = (c + quiet) * scale;
                    for (int dy = 0; dy < scale; dy++) {
                        int rowOff = (startY + dy) * outDim + startX;
                        for (int dx = 0; dx < scale; dx++) {
                            pixels[rowOff + dx] = darkColor;
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, outDim, outDim, Bitmap.Config.ARGB_8888);
    }

    /**
     * Safely truncates UTF-8 text on valid Unicode code-point / vCard line boundaries
     * while strictly preserving END:VCARD if present.
     */
    public static String truncateForQrSafe(String text, int maxBytes) {
        byte[] full = text.getBytes(StandardCharsets.UTF_8);
        if (full.length <= maxBytes) return text;

        boolean isVcard = text.toUpperCase().contains("END:VCARD");
        String footer = isVcard ? "END:VCARD\r\n" : "";
        int footerBytes = footer.getBytes(StandardCharsets.UTF_8).length;
        int budget = Math.max(32, maxBytes - footerBytes);

        if (isVcard) {
            String[] lines = text.split("\\r?\\n");
            StringBuilder sb = new StringBuilder();
            int used = 0;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("END:VCARD")) continue;
                String candidate = line + "\r\n";
                int cBytes = candidate.getBytes(StandardCharsets.UTF_8).length;
                if (used + cBytes <= budget) {
                    sb.append(candidate);
                    used += cBytes;
                } else if (trimmed.toUpperCase().startsWith("FN:")) {
                    String clipped = stripDanglingBackslash(clipUtf8CodePoints(line, Math.max(8, budget - used - 2))) + "\r\n";
                    int clBytes = clipped.getBytes(StandardCharsets.UTF_8).length;
                    if (used + clBytes <= budget) {
                        sb.append(clipped);
                        used += clBytes;
                    }
                } else if (trimmed.toUpperCase().startsWith("N:")) {
                    int avail = budget - used - 2;
                    if (avail >= 10) {
                        String body = line.substring(2);
                        String[] comps = body.split(";", -1);
                        int perComp = Math.max(1, (avail - 6) / 3);
                        String c0 = comps.length > 0 ? stripDanglingBackslash(clipUtf8CodePoints(comps[0], perComp)) : "";
                        String c1 = comps.length > 1 ? stripDanglingBackslash(clipUtf8CodePoints(comps[1], perComp)) : "";
                        String c2 = comps.length > 2 ? stripDanglingBackslash(clipUtf8CodePoints(comps[2], perComp)) : "";
                        String rebuilt = "N:" + c0 + ";" + c1 + ";" + c2 + ";;\r\n";
                        int rbBytes = rebuilt.getBytes(StandardCharsets.UTF_8).length;
                        if (used + rbBytes <= budget) {
                            sb.append(rebuilt);
                            used += rbBytes;
                        }
                    }
                }
            }
            sb.append(footer);
            return sb.toString();
        }

        return clipUtf8CodePoints(text, maxBytes);
    }

    private static String stripDanglingBackslash(String s) {
        int trailing = 0;
        for (int i = s.length() - 1; i >= 0 && s.charAt(i) == '\\'; i--) trailing++;
        if (trailing % 2 == 1) {
            return s.substring(0, s.length() - 1);
        }
        return s;
    }

    private static String clipUtf8CodePoints(String s, int maxBytes) {
        StringBuilder sb = new StringBuilder();
        int used = 0;
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            int charCount = Character.charCount(cp);
            int cpBytes = cp <= 0x7F ? 1 : (cp <= 0x7FF ? 2 : (cp <= 0xFFFF ? 3 : 4));
            if (used + cpBytes > maxBytes) break;
            sb.appendCodePoint(cp);
            used += cpBytes;
            i += charCount;
        }
        return sb.toString();
    }

    private static int chooseVersion(int byteLen) {
        for (int v = 1; v <= 20; v++) {
            int dataCapBytes = TOTAL_CODEWORDS[v] - EC_PER_BLOCK[v] * NUM_BLOCKS[v];
            int headerBits = 4 + (v <= 9 ? 8 : 16);
            int neededBytes = (headerBits + byteLen * 8 + 7) / 8;
            if (neededBytes <= dataCapBytes) return v;
        }
        return 20;
    }

    private static boolean[][] encodeMatrix(byte[] payload, int v) {
        int totalCw = TOTAL_CODEWORDS[v];
        int numBlocks = NUM_BLOCKS[v];
        int ecLen = EC_PER_BLOCK[v];
        int dataCwCap = totalCw - ecLen * numBlocks;

        // 1. Build bit stream: Mode 0100 (Byte), count (8 or 16 bits), data, terminator, pad
        BitBuffer bb = new BitBuffer();
        bb.appendBits(0b0100, 4);
        bb.appendBits(payload.length, v <= 9 ? 8 : 16);
        for (byte b : payload) bb.appendBits(b & 0xFF, 8);

        int capBits = dataCwCap * 8;
        bb.appendBits(0, Math.min(4, capBits - bb.bitLength));
        bb.appendBits(0, (8 - (bb.bitLength % 8)) % 8);

        for (int padByte = 0xEC; bb.bitLength < capBits; padByte ^= (0xEC ^ 0x11)) {
            bb.appendBits(padByte, 8);
        }

        byte[] dataCw = bb.toBytes(dataCwCap);

        // 2. Reed-Solomon ECC & Block interleaving
        byte[] allCodewords = addEccAndInterleave(dataCw, v, totalCw, numBlocks, ecLen);

        // 3. Draw function patterns
        int size = v * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFinderPattern(modules, isFunction, 3, 3);
        drawFinderPattern(modules, isFunction, size - 4, 3);
        drawFinderPattern(modules, isFunction, 3, size - 4);

        for (int i = 0; i < size; i++) {
            if (!isFunction[6][i]) {
                modules[6][i] = (i % 2 == 0);
                isFunction[6][i] = true;
            }
            if (!isFunction[i][6]) {
                modules[i][6] = (i % 2 == 0);
                isFunction[i][6] = true;
            }
        }

        int[] align = ALIGNMENT_CENTERS[v];
        for (int ar : align) {
            for (int ac : align) {
                if ((ar == 6 && ac == 6) || (ar == 6 && ac == size - 7) || (ar == size - 7 && ac == 6)) {
                    continue;
                }
                drawAlignmentPattern(modules, isFunction, ar, ac);
            }
        }

        // Reserve format bits & dark module
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                isFunction[8][i] = true;
                isFunction[i][8] = true;
            }
        }
        for (int i = 0; i < 8; i++) {
            isFunction[8][size - 1 - i] = true;
            isFunction[size - 1 - i][8] = true;
        }
        modules[size - 8][8] = true;
        isFunction[size - 8][8] = true;

        if (v >= 7) {
            drawVersionInfo(modules, isFunction, v, size);
        }

        // 4. Zigzag data placement
        int bitIdx = 0;
        int totalBits = allCodewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? (size - 1 - vert) : vert;
                    if (!isFunction[y][x] && bitIdx < totalBits) {
                        boolean bit = ((allCodewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                        modules[y][x] = bit;
                        bitIdx++;
                    }
                }
            }
        }

        // 5. Apply best mask out of 0..7 (choose lowest ISO/IEC 18004 penalty N1..N4)
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            boolean[][] trial = copyMatrix(modules);
            applyMask(trial, isFunction, m);
            drawFormatBits(trial, m, size);
            int pen = computePenalty(trial);
            if (pen < bestPenalty) {
                bestPenalty = pen;
                bestMask = m;
            }
        }

        applyMask(modules, isFunction, bestMask);
        drawFormatBits(modules, bestMask, size);
        return modules;
    }

    private static byte[] addEccAndInterleave(byte[] data, int v, int totalCw, int numBlocks, int ecLen) {
        int numShortBlocks = numBlocks - (totalCw % numBlocks);
        int shortBlockTotalLen = totalCw / numBlocks;
        int shortDataLen = shortBlockTotalLen - ecLen;

        byte[][] dataBlocks = new byte[numBlocks][];
        byte[][] ecBlocks = new byte[numBlocks][];
        byte[] rsDiv = reedSolomonDivisor(ecLen);

        int k = 0;
        for (int i = 0; i < numBlocks; i++) {
            int datLen = shortDataLen + (i < numShortBlocks ? 0 : 1);
            byte[] dat = Arrays.copyOfRange(data, k, k + datLen);
            k += datLen;
            dataBlocks[i] = dat;
            ecBlocks[i] = reedSolomonRemainder(dat, rsDiv);
        }

        byte[] result = new byte[totalCw];
        int outIdx = 0;
        int maxDataLen = shortDataLen + (numShortBlocks < numBlocks ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    result[outIdx++] = dataBlocks[b][i];
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                result[outIdx++] = ecBlocks[b][i];
            }
        }
        return result;
    }

    private static byte[] reedSolomonDivisor(int degree) {
        byte[] res = new byte[degree];
        res[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                res[j] = (byte) gfMultiply(res[j] & 0xFF, root);
                if (j + 1 < degree) res[j] ^= res[j + 1];
            }
            root = gfMultiply(root, 0x02);
        }
        return res;
    }

    private static byte[] reedSolomonRemainder(byte[] data, byte[] divisor) {
        byte[] res = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ res[0]) & 0xFF;
            System.arraycopy(res, 1, res, 0, res.length - 1);
            res[res.length - 1] = 0;
            for (int i = 0; i < divisor.length; i++) {
                res[i] ^= (byte) gfMultiply(divisor[i] & 0xFF, factor);
            }
        }
        return res;
    }

    private static int gfMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static void drawFinderPattern(boolean[][] mod, boolean[][] fn, int cx, int cy) {
        int size = mod.length;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    mod[y][x] = (dist != 2 && dist != 4);
                    fn[y][x] = true;
                }
            }
        }
    }

    private static void drawAlignmentPattern(boolean[][] mod, boolean[][] fn, int cr, int cc) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int dist = Math.max(Math.abs(dr), Math.abs(dc));
                mod[cr + dr][cc + dc] = (dist != 1);
                fn[cr + dr][cc + dc] = true;
            }
        }
    }

    private static void drawVersionInfo(boolean[][] mod, boolean[][] fn, int v, int size) {
        int rem = v;
        for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        int bits = (v << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean b = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int c = i / 3;
            mod[c][a] = b; fn[c][a] = true;
            mod[a][c] = b; fn[a][c] = true;
        }
    }

    private static void drawFormatBits(boolean[][] mod, int mask, int size) {
        // EC Level L = 01
        int data = (0b01 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;

        for (int i = 0; i <= 5; i++) mod[8][i] = getBit(bits, i);
        mod[8][7] = getBit(bits, 6);
        mod[8][8] = getBit(bits, 7);
        mod[7][8] = getBit(bits, 8);
        for (int i = 9; i < 15; i++) mod[14 - i][8] = getBit(bits, i);

        for (int i = 0; i < 8; i++) mod[8][size - 1 - i] = getBit(bits, i);
        for (int i = 8; i < 15; i++) mod[size - 15 + i][8] = getBit(bits, i);
    }

    private static boolean getBit(int x, int i) {
        return ((x >>> i) & 1) != 0;
    }

    private static void applyMask(boolean[][] mod, boolean[][] fn, int mask) {
        int size = mod.length;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (fn[r][c]) continue;
                boolean inv;
                switch (mask) {
                    case 0: inv = (r + c) % 2 == 0; break;
                    case 1: inv = r % 2 == 0; break;
                    case 2: inv = c % 3 == 0; break;
                    case 3: inv = (r + c) % 3 == 0; break;
                    case 4: inv = (r / 2 + c / 3) % 2 == 0; break;
                    case 5: inv = (r * c) % 2 + (r * c) % 3 == 0; break;
                    case 6: inv = ((r * c) % 2 + (r * c) % 3) % 2 == 0; break;
                    default: inv = ((r + c) % 2 + (r * c) % 3) % 2 == 0; break;
                }
                if (inv) mod[r][c] = !mod[r][c];
            }
        }
    }

    private static int computePenalty(boolean[][] mod) {
        int size = mod.length;
        int penalty = 0;

        // N1: Adjacent modules in row/column in same color (5+ consecutive)
        for (int r = 0; r < size; r++) {
            int run = 1;
            for (int c = 1; c < size; c++) {
                if (mod[r][c] == mod[r][c - 1]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else run = 1;
            }
        }
        for (int c = 0; c < size; c++) {
            int run = 1;
            for (int r = 1; r < size; r++) {
                if (mod[r][c] == mod[r - 1][c]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else run = 1;
            }
        }

        // N2: 2x2 blocks of same color
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean color = mod[r][c];
                if (color == mod[r][c + 1] && color == mod[r + 1][c] && color == mod[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }

        // N3: Finder-like 1:1:3:1:1 patterns preceded or followed by 4 light modules
        for (int r = 0; r < size; r++) {
            int bits = 0;
            for (int c = 0; c < size; c++) {
                bits = ((bits << 1) & 0x7FF) | (mod[r][c] ? 1 : 0);
                if (c >= 10 && (bits == 0b10111010000 || bits == 0b00001011101)) {
                    penalty += 40;
                }
            }
        }
        for (int c = 0; c < size; c++) {
            int bits = 0;
            for (int r = 0; r < size; r++) {
                bits = ((bits << 1) & 0x7FF) | (mod[r][c] ? 1 : 0);
                if (r >= 10 && (bits == 0b10111010000 || bits == 0b00001011101)) {
                    penalty += 40;
                }
            }
        }

        // N4: Balance of dark and light modules
        int dark = 0;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (mod[r][c]) dark++;
            }
        }
        int total = size * size;
        int k = Math.abs(dark * 20 - total * 10) / total;
        penalty += k * 10;

        return penalty;
    }

    private static boolean[][] copyMatrix(boolean[][] src) {
        boolean[][] out = new boolean[src.length][src.length];
        for (int i = 0; i < src.length; i++) {
            System.arraycopy(src[i], 0, out[i], 0, src[i].length);
        }
        return out;
    }

    private static class BitBuffer {
        byte[] buf = new byte[1200];
        int bitLength = 0;

        void appendBits(int val, int len) {
            for (int i = len - 1; i >= 0; i--) {
                if (((val >>> i) & 1) != 0) {
                    buf[bitLength >>> 3] |= (1 << (7 - (bitLength & 7)));
                }
                bitLength++;
            }
        }

        byte[] toBytes(int len) {
            return Arrays.copyOf(buf, len);
        }
    }
}
