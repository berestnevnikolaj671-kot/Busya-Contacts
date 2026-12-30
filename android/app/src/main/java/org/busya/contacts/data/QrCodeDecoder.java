package org.busya.contacts.data;

import android.graphics.Bitmap;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure-Java 100% Offline ISO/IEC 18004 QR Code Decoder (Versions 1..20, EC Levels L/M/Q/H).
 * Decodes QR codes from camera photos, gallery screenshots, and PNG business cards with zero external libraries.
 */
public class QrCodeDecoder {

    // Total codewords for Versions 1..20
    private static final int[] TOTAL_CODEWORDS = {
            0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346,
            404, 466, 532, 581, 655, 733, 815, 901, 991, 1085
    };

    // EC codewords per block: [ecIndex 0=L, 1=M, 2=Q, 3=H][version 1..20]
    private static final int[][] EC_PER_BLOCK = {
            {0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28}, // L
            {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26}, // M
            {0, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30}, // Q
            {0, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28}  // H
    };

    // Number of blocks: [ecIndex 0=L, 1=M, 2=Q, 3=H][version 1..20]
    private static final int[][] NUM_BLOCKS = {
            {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8},     // L
            {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16}, // M
            {0, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20}, // Q
            {0, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25} // H
    };

    private static final int[][] ALIGNMENT_CENTERS = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50},
            {6, 30, 54}, {6, 32, 58}, {6, 34, 62}, {6, 26, 46, 66},
            {6, 26, 48, 70}, {6, 26, 50, 74}, {6, 30, 54, 78},
            {6, 30, 56, 82}, {6, 30, 58, 86}, {6, 34, 62, 90}
    };

    private static final char[] ALPHANUM_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:".toCharArray();

    // GF(256) tables with primitive polynomial 0x11D
    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];
    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private static class FinderCenter {
        float x, y, moduleSize;
        int count;
        FinderCenter(float x, float y, float ms, int c) {
            this.x = x; this.y = y; this.moduleSize = ms; this.count = c;
        }
    }

    public static String decode(Bitmap bmp) {
        if (bmp == null) return null;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 21 || h < 21) return null;

        Bitmap working = bmp;
        boolean createdScaled = false;
        int maxDim = Math.max(w, h);
        if (maxDim > 1400) {
            float ratio = 1200f / maxDim;
            int nw = Math.max(21, Math.round(w * ratio));
            int nh = Math.max(21, Math.round(h * ratio));
            working = Bitmap.createScaledBitmap(bmp, nw, nh, true);
            createdScaled = (working != bmp);
            w = working.getWidth();
            h = working.getHeight();
        }
        try {
            int[] pixels = new int[w * h];
            working.getPixels(pixels, 0, w, 0, 0, w, h);
            return decodePixels(pixels, w, h);
        } finally {
            if (createdScaled) working.recycle();
        }
    }

    public static String decodePixels(int[] pixels, int w, int h) {
        if (pixels == null || w < 21 || h < 21 || pixels.length < w * h) return null;

        // Convert to grayscale luminance [0..255]
        int[] lum = new int[w * h];
        long sumAll = 0;
        for (int i = 0; i < w * h; i++) {
            int argb = pixels[i];
            int r = (argb >>> 16) & 0xFF;
            int g = (argb >>> 8) & 0xFF;
            int b = argb & 0xFF;
            int y = (r * 77 + g * 150 + b * 29) >>> 8;
            lum[i] = y;
            sumAll += y;
        }

        // Try adaptive integral-image threshold first, then global mean threshold
        boolean[][] adaptiveBin = binarizeAdaptive(lum, w, h);
        String res = decodeBinaryImage(adaptiveBin, w, h);
        if (res != null) return res;

        int globalMean = (int) (sumAll / (w * h));
        boolean[][] globalBin = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            int off = y * w;
            for (int x = 0; x < w; x++) {
                globalBin[y][x] = lum[off + x] < globalMean;
            }
        }
        return decodeBinaryImage(globalBin, w, h);
    }

    private static boolean[][] binarizeAdaptive(int[] lum, int w, int h) {
        long[] integral = new long[(w + 1) * (h + 1)];
        int stride = w + 1;
        for (int y = 0; y < h; y++) {
            long rowSum = 0;
            int lumOff = y * w;
            int intOff = (y + 1) * stride;
            int prevOff = y * stride;
            for (int x = 0; x < w; x++) {
                rowSum += lum[lumOff + x];
                integral[intOff + x + 1] = integral[prevOff + x + 1] + rowSum;
            }
        }

        boolean[][] bin = new boolean[h][w];
        int radius = Math.max(12, Math.min(w, h) / 14);
        for (int y = 0; y < h; y++) {
            int y0 = Math.max(0, y - radius);
            int y1 = Math.min(h, y + radius + 1);
            int lumOff = y * w;
            for (int x = 0; x < w; x++) {
                int x0 = Math.max(0, x - radius);
                int x1 = Math.min(w, x + radius + 1);
                int area = (x1 - x0) * (y1 - y0);
                long sum = integral[y1 * stride + x1]
                        - integral[y0 * stride + x1]
                        - integral[y1 * stride + x0]
                        + integral[y0 * stride + x0];
                int avg = (int) (sum / area);
                bin[y][x] = lum[lumOff + x] < (avg - 7);
            }
        }
        return bin;
    }

    private static String decodeBinaryImage(boolean[][] bin, int w, int h) {
        List<FinderCenter> centers = findFinderPatterns(bin, w, h);
        if (centers.size() < 3) return null;

        // Sort by detection hit count & consistency
        Collections.sort(centers, new Comparator<FinderCenter>() {
            @Override
            public int compare(FinderCenter a, FinderCenter b) {
                return Integer.compare(b.count, a.count);
            }
        });

        int maxCand = Math.min(centers.size(), 10);
        for (int i = 0; i < maxCand; i++) {
            for (int j = i + 1; j < maxCand; j++) {
                for (int k = j + 1; k < maxCand; k++) {
                    FinderCenter[] ordered = orderFinderTriplet(centers.get(i), centers.get(j), centers.get(k));
                    if (ordered == null) continue;
                    String decoded = tryDecodeFromTriplet(bin, w, h, ordered[0], ordered[1], ordered[2]);
                    if (decoded != null) return decoded;
                }
            }
        }
        return null;
    }

    private static List<FinderCenter> findFinderPatterns(boolean[][] bin, int w, int h) {
        List<FinderCenter> centers = new ArrayList<>();
        int[] counts = new int[5];

        for (int y = 0; y < h; y++) {
            counts[0] = counts[1] = counts[2] = counts[3] = counts[4] = 0;
            int state = 0;
            for (int x = 0; x < w; x++) {
                if (bin[y][x]) { // Dark
                    if ((state & 1) == 1) state++;
                    counts[state]++;
                } else { // Light
                    if ((state & 1) == 1) {
                        counts[state]++;
                    } else {
                        if (state == 4) {
                            if (foundRatio(counts)) {
                                handlePossibleCenter(bin, w, h, counts, y, x, centers);
                            }
                            counts[0] = counts[2];
                            counts[1] = counts[3];
                            counts[2] = counts[4];
                            counts[3] = 1;
                            counts[4] = 0;
                            state = 3;
                        } else {
                            state++;
                            counts[state]++;
                        }
                    }
                }
            }
            if (foundRatio(counts)) {
                handlePossibleCenter(bin, w, h, counts, y, w, centers);
            }
        }
        return centers;
    }

    private static boolean foundRatio(int[] c) {
        int total = 0;
        for (int i = 0; i < 5; i++) {
            if (c[i] == 0) return false;
            total += c[i];
        }
        if (total < 7) return false;
        float ms = total / 7.0f;
        float maxVar = ms * 0.65f;
        return Math.abs(ms - c[0]) < maxVar
                && Math.abs(ms - c[1]) < maxVar
                && Math.abs(3.0f * ms - c[2]) < 3.0f * maxVar
                && Math.abs(ms - c[3]) < maxVar
                && Math.abs(ms - c[4]) < maxVar;
    }

    private static void handlePossibleCenter(boolean[][] bin, int w, int h, int[] hCounts,
                                             int row, int endX, List<FinderCenter> centers) {
        int hTotal = hCounts[0] + hCounts[1] + hCounts[2] + hCounts[3] + hCounts[4];
        float cx = endX - hCounts[4] - hCounts[3] - hCounts[2] / 2.0f;
        int ix = (int) cx;
        if (ix < 0 || ix >= w) return;

        float cy = crossCheckVertical(bin, h, row, ix, hCounts[2], hTotal);
        if (Float.isNaN(cy)) return;
        float rcx = crossCheckHorizontal(bin, w, ix, (int) cy, hCounts[2], hTotal);
        if (Float.isNaN(rcx)) return;
        if (!crossCheckDiagonal(bin, w, h, (int) cy, (int) rcx, hCounts[2], hTotal)) return;

        float estMs = hTotal / 7.0f;
        for (FinderCenter existing : centers) {
            float dx = Math.abs(rcx - existing.x);
            float dy = Math.abs(cy - existing.y);
            if (dx <= estMs * 1.6f && dy <= estMs * 1.6f && Math.abs(estMs - existing.moduleSize) <= Math.max(2f, existing.moduleSize * 0.5f)) {
                int nc = existing.count + 1;
                existing.x = (existing.x * existing.count + rcx) / nc;
                existing.y = (existing.y * existing.count + cy) / nc;
                existing.moduleSize = (existing.moduleSize * existing.count + estMs) / nc;
                existing.count = nc;
                return;
            }
        }
        centers.add(new FinderCenter(rcx, cy, estMs, 1));
    }

    private static float crossCheckVertical(boolean[][] bin, int h, int startRow, int centerCol, int maxCount, int origTotal) {
        int[] c = new int[5];
        int r = startRow;
        while (r >= 0 && bin[r][centerCol]) { c[2]++; r--; }
        if (r < 0) return Float.NaN;
        while (r >= 0 && !bin[r][centerCol] && c[1] <= maxCount) { c[1]++; r--; }
        if (r < 0 || c[1] > maxCount) return Float.NaN;
        while (r >= 0 && bin[r][centerCol] && c[0] <= maxCount) { c[0]++; r--; }
        if (c[0] > maxCount) return Float.NaN;

        r = startRow + 1;
        while (r < h && bin[r][centerCol]) { c[2]++; r++; }
        if (r == h) return Float.NaN;
        while (r < h && !bin[r][centerCol] && c[3] < maxCount) { c[3]++; r++; }
        if (r == h || c[3] >= maxCount) return Float.NaN;
        while (r < h && bin[r][centerCol] && c[4] < maxCount) { c[4]++; r++; }
        if (c[4] >= maxCount) return Float.NaN;

        int vTotal = c[0] + c[1] + c[2] + c[3] + c[4];
        if (5 * Math.abs(vTotal - origTotal) >= 2 * origTotal) return Float.NaN;
        return foundRatio(c) ? (r - c[4] - c[3] - c[2] / 2.0f) : Float.NaN;
    }

    private static float crossCheckHorizontal(boolean[][] bin, int w, int startCol, int centerRow, int maxCount, int origTotal) {
        int[] c = new int[5];
        int col = startCol;
        while (col >= 0 && bin[centerRow][col]) { c[2]++; col--; }
        if (col < 0) return Float.NaN;
        while (col >= 0 && !bin[centerRow][col] && c[1] <= maxCount) { c[1]++; col--; }
        if (col < 0 || c[1] > maxCount) return Float.NaN;
        while (col >= 0 && bin[centerRow][col] && c[0] <= maxCount) { c[0]++; col--; }
        if (c[0] > maxCount) return Float.NaN;

        col = startCol + 1;
        while (col < w && bin[centerRow][col]) { c[2]++; col++; }
        if (col == w) return Float.NaN;
        while (col < w && !bin[centerRow][col] && c[3] < maxCount) { c[3]++; col++; }
        if (col == w || c[3] >= maxCount) return Float.NaN;
        while (col < w && bin[centerRow][col] && c[4] < maxCount) { c[4]++; col++; }
        if (c[4] >= maxCount) return Float.NaN;

        int hTotal = c[0] + c[1] + c[2] + c[3] + c[4];
        if (5 * Math.abs(hTotal - origTotal) >= 2 * origTotal) return Float.NaN;
        return foundRatio(c) ? (col - c[4] - c[3] - c[2] / 2.0f) : Float.NaN;
    }

    private static boolean crossCheckDiagonal(boolean[][] bin, int w, int h, int cr, int cc, int maxCount, int origTotal) {
        int[] c = new int[5];
        int i = 0;
        while (cr >= i && cc >= i && bin[cr - i][cc - i]) { c[2]++; i++; }
        if (cr < i || cc < i) return false;
        while (cr >= i && cc >= i && !bin[cr - i][cc - i] && c[1] <= maxCount) { c[1]++; i++; }
        if (cr < i || cc < i || c[1] > maxCount) return false;
        while (cr >= i && cc >= i && bin[cr - i][cc - i] && c[0] <= maxCount) { c[0]++; i++; }
        if (c[0] > maxCount) return false;

        i = 1;
        while (cr + i < h && cc + i < w && bin[cr + i][cc + i]) { c[2]++; i++; }
        if (cr + i >= h || cc + i >= w) return false;
        while (cr + i < h && cc + i < w && !bin[cr + i][cc + i] && c[3] < maxCount) { c[3]++; i++; }
        if (cr + i >= h || cc + i >= w || c[3] >= maxCount) return false;
        while (cr + i < h && cc + i < w && bin[cr + i][cc + i] && c[4] < maxCount) { c[4]++; i++; }
        if (c[4] >= maxCount) return false;

        int dTotal = c[0] + c[1] + c[2] + c[3] + c[4];
        return Math.abs(dTotal - origTotal) < 2 * origTotal && foundRatio(c);
    }

    private static FinderCenter[] orderFinderTriplet(FinderCenter a, FinderCenter b, FinderCenter c) {
        float avgMs = (a.moduleSize + b.moduleSize + c.moduleSize) / 3.0f;
        if (Math.abs(a.moduleSize - avgMs) > avgMs * 0.55f
                || Math.abs(b.moduleSize - avgMs) > avgMs * 0.55f
                || Math.abs(c.moduleSize - avgMs) > avgMs * 0.55f) {
            return null;
        }
        float dab = dist(a, b);
        float dbc = dist(b, c);
        float dac = dist(a, c);

        FinderCenter tl, p1, p2;
        float leg1, leg2, hyp;
        if (dbc >= dab && dbc >= dac) {
            tl = a; p1 = b; p2 = c; leg1 = dab; leg2 = dac; hyp = dbc;
        } else if (dac >= dab && dac >= dbc) {
            tl = b; p1 = a; p2 = c; leg1 = dab; leg2 = dbc; hyp = dac;
        } else {
            tl = c; p1 = a; p2 = b; leg1 = dac; leg2 = dbc; hyp = dab;
        }

        if (leg1 < avgMs * 10 || leg2 < avgMs * 10) return null;
        if (Math.abs(leg1 - leg2) > Math.max(leg1, leg2) * 0.28f) return null;
        float expectedHyp = (float) Math.hypot(leg1, leg2);
        if (Math.abs(hyp - expectedHyp) > expectedHyp * 0.22f) return null;

        // Cross product (p1 - tl) x (p2 - tl): in screen coordinates (Y down), TR->BL gives positive Z when p1=TR, p2=BL
        float cross = (p1.x - tl.x) * (p2.y - tl.y) - (p1.y - tl.y) * (p2.x - tl.x);
        FinderCenter tr = cross > 0 ? p1 : p2;
        FinderCenter bl = cross > 0 ? p2 : p1;
        return new FinderCenter[]{tl, tr, bl};
    }

    private static float dist(FinderCenter a, FinderCenter b) {
        return (float) Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static String tryDecodeFromTriplet(boolean[][] bin, int w, int h,
                                               FinderCenter tl, FinderCenter tr, FinderCenter bl) {
        float avgMs = (tl.moduleSize + tr.moduleSize + bl.moduleSize) / 3.0f;
        float dTop = dist(tl, tr);
        float dLeft = dist(tl, bl);
        int estDim = Math.round(((dTop + dLeft) / 2.0f) / avgMs) + 7;
        int estVer = Math.round((estDim - 17) / 4.0f);

        int[] candidateVers = {estVer, estVer - 1, estVer + 1, estVer - 2, estVer + 2};
        for (int v : candidateVers) {
            if (v < 1 || v > 20) continue;
            int dim = v * 4 + 17;
            float span = dim - 7.0f;

            // Optional 4th point: locate bottom-right alignment pattern on v >= 2 for perspective accuracy
            float brX = tr.x - tl.x + bl.x;
            float brY = tr.y - tl.y + bl.y;
            boolean hasAlign = false;
            float alX = 0, alY = 0;
            if (v >= 2) {
                float ratio = (dim - 6.5f - 3.5f) / span;
                float estAx = tl.x + (tr.x - tl.x) * ratio + (bl.x - tl.x) * ratio;
                float estAy = tl.y + (tr.y - tl.y) * ratio + (bl.y - tl.y) * ratio;
                float[] foundAlign = findAlignmentNear(bin, w, h, estAx, estAy, avgMs);
                if (foundAlign != null) {
                    hasAlign = true;
                    alX = foundAlign[0];
                    alY = foundAlign[1];
                }
            }

            boolean[][] grid = new boolean[dim][dim];
            double[] homography = hasAlign
                    ? computeQuadToQuad(3.5, 3.5, dim - 3.5, 3.5, dim - 6.5, dim - 6.5, 3.5, dim - 3.5,
                    tl.x, tl.y, tr.x, tr.y, alX, alY, bl.x, bl.y)
                    : null;

            for (int r = 0; r < dim; r++) {
                float mr = r + 0.5f;
                for (int c = 0; c < dim; c++) {
                    float mc = c + 0.5f;
                    int px, py;
                    if (homography != null) {
                        double denom = homography[6] * mc + homography[7] * mr + homography[8];
                        px = (int) Math.round((homography[0] * mc + homography[1] * mr + homography[2]) / denom);
                        py = (int) Math.round((homography[3] * mc + homography[4] * mr + homography[5]) / denom);
                    } else {
                        float u = (mc - 3.5f) / span;
                        float vv = (mr - 3.5f) / span;
                        px = Math.round(tl.x + u * (tr.x - tl.x) + vv * (bl.x - tl.x) + u * vv * (brX - tr.x - bl.x + tl.x));
                        py = Math.round(tl.y + u * (tr.y - tl.y) + vv * (bl.y - tl.y) + u * vv * (brY - tr.y - bl.y + tl.y));
                    }
                    if (px >= 0 && px < w && py >= 0 && py < h) {
                        grid[r][c] = bin[py][px];
                    }
                }
            }

            String res = decodeSampledMatrix(grid, v);
            if (res != null) return res;
        }
        return null;
    }

    private static float[] findAlignmentNear(boolean[][] bin, int w, int h, float estX, float estY, float ms) {
        int rad = Math.max(4, Math.round(ms * 3.5f));
        int x0 = Math.max(2, Math.round(estX) - rad);
        int x1 = Math.min(w - 3, Math.round(estX) + rad);
        int y0 = Math.max(2, Math.round(estY) - rad);
        int y1 = Math.min(h - 3, Math.round(estY) + rad);

        float bestDist = Float.MAX_VALUE;
        float[] best = null;
        int[] c = new int[3];
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (!bin[y][x]) continue; // Center of alignment pattern is dark (1:1:1 light:dark:light inside 5x5)
                // Check 1:1:1 light-dark-light horizontally & vertically around (x, y)
                c[0] = c[1] = c[2] = 0;
                int xl = x;
                while (xl >= 0 && bin[y][xl] && c[1] <= rad) { c[1]++; xl--; }
                int xr = x + 1;
                while (xr < w && bin[y][xr] && c[1] <= rad) { c[1]++; xr++; }
                while (xl >= 0 && !bin[y][xl] && c[0] <= rad) { c[0]++; xl--; }
                while (xr < w && !bin[y][xr] && c[2] <= rad) { c[2]++; xr++; }
                if (c[0] == 0 || c[1] == 0 || c[2] == 0) continue;
                if (Math.abs(c[0] - ms) > ms * 0.8f || Math.abs(c[1] - ms) > ms * 0.8f || Math.abs(c[2] - ms) > ms * 0.8f) continue;

                float cx = xr - c[2] - c[1] / 2.0f;
                int ix = Math.round(cx);
                int[] vc = new int[3];
                int yu = y;
                while (yu >= 0 && bin[yu][ix] && vc[1] <= rad) { vc[1]++; yu--; }
                int yd = y + 1;
                while (yd < h && bin[yd][ix] && vc[1] <= rad) { vc[1]++; yd++; }
                while (yu >= 0 && !bin[yu][ix] && vc[0] <= rad) { vc[0]++; yu--; }
                while (yd < h && !bin[yd][ix] && vc[2] <= rad) { vc[2]++; yd++; }
                if (vc[0] == 0 || vc[1] == 0 || vc[2] == 0) continue;
                if (Math.abs(vc[0] - ms) > ms * 0.8f || Math.abs(vc[1] - ms) > ms * 0.8f || Math.abs(vc[2] - ms) > ms * 0.8f) continue;

                float cy = yd - vc[2] - vc[1] / 2.0f;
                float d = (cx - estX) * (cx - estX) + (cy - estY) * (cy - estY);
                if (d < bestDist) {
                    bestDist = d;
                    best = new float[]{cx, cy};
                }
            }
        }
        return best;
    }

    private static double[] computeQuadToQuad(double x0, double y0, double x1, double y1,
                                              double x2, double y2, double x3, double y3,
                                              double u0, double v0, double u1, double v1,
                                              double u2, double v2, double u3, double v3) {
        double[] sToUnit = squareToQuad(x0, y0, x1, y1, x2, y2, x3, y3);
        double[] dFromUnit = squareToQuad(u0, v0, u1, v1, u2, v2, u3, v3);
        if (sToUnit == null || dFromUnit == null) return null;
        double[] unitToS = adjugate3x3(sToUnit);
        return mul3x3(dFromUnit, unitToS);
    }

    private static double[] squareToQuad(double x0, double y0, double x1, double y1,
                                         double x2, double y2, double x3, double y3) {
        double dx3 = x0 - x1 + x2 - x3;
        double dy3 = y0 - y1 + y2 - y3;
        if (Math.abs(dx3) < 1e-9 && Math.abs(dy3) < 1e-9) {
            return new double[]{
                    x1 - x0, x3 - x0, x0,
                    y1 - y0, y3 - y0, y0,
                    0, 0, 1
            };
        }
        double dx1 = x1 - x2;
        double dx2 = x3 - x2;
        double dy1 = y1 - y2;
        double dy2 = y3 - y2;
        double denom = dx1 * dy2 - dx2 * dy1;
        if (Math.abs(denom) < 1e-9) return null;
        double a13 = (dx3 * dy2 - dx2 * dy3) / denom;
        double a23 = (dx1 * dy3 - dx3 * dy1) / denom;
        return new double[]{
                x1 - x0 + a13 * x1, x3 - x0 + a23 * x3, x0,
                y1 - y0 + a13 * y1, y3 - y0 + a23 * y3, y0,
                a13, a23, 1.0
        };
    }

    private static double[] adjugate3x3(double[] m) {
        return new double[]{
                m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
                m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
                m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]
        };
    }

    private static double[] mul3x3(double[] a, double[] b) {
        double[] r = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                r[row * 3 + col] = a[row * 3] * b[col]
                        + a[row * 3 + 1] * b[3 + col]
                        + a[row * 3 + 2] * b[6 + col];
            }
        }
        return r;
    }

    public static String decodeSampledMatrix(boolean[][] grid, int v) {
        int size = v * 4 + 17;
        if (grid.length != size) return null;

        // Read both Format Information copies (15 bits each)
        int fmt1 = 0;
        for (int i = 0; i <= 5; i++) if (grid[8][i]) fmt1 |= (1 << i);
        if (grid[8][7]) fmt1 |= (1 << 6);
        if (grid[8][8]) fmt1 |= (1 << 7);
        if (grid[7][8]) fmt1 |= (1 << 8);
        for (int i = 9; i < 15; i++) if (grid[14 - i][8]) fmt1 |= (1 << i);

        int fmt2 = 0;
        for (int i = 0; i < 8; i++) if (grid[8][size - 1 - i]) fmt2 |= (1 << i);
        for (int i = 8; i < 15; i++) if (grid[size - 15 + i][8]) fmt2 |= (1 << i);

        int fmtData = decodeFormatInfo(fmt1, fmt2);
        if (fmtData < 0) return null;

        int ecBits = (fmtData >>> 3) & 0x03; // 01=L, 00=M, 11=Q, 10=H
        int mask = fmtData & 0x07;
        int ecIdx = ecBits == 0b01 ? 0 : (ecBits == 0b00 ? 1 : (ecBits == 0b11 ? 2 : 3));

        boolean[][] isFunction = buildFunctionMask(v, size);
        boolean[][] unmasked = new boolean[size][size];
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                boolean bit = grid[r][c];
                if (!isFunction[r][c] && maskBit(mask, r, c)) {
                    bit = !bit;
                }
                unmasked[r][c] = bit;
            }
        }

        int totalCw = TOTAL_CODEWORDS[v];
        byte[] rawCw = new byte[totalCw];
        int bitIdx = 0;
        int maxBits = totalCw * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? (size - 1 - vert) : vert;
                    if (!isFunction[y][x] && bitIdx < maxBits) {
                        if (unmasked[y][x]) {
                            rawCw[bitIdx >>> 3] |= (1 << (7 - (bitIdx & 7)));
                        }
                        bitIdx++;
                    }
                }
            }
        }

        int numBlocks = NUM_BLOCKS[ecIdx][v];
        int ecLen = EC_PER_BLOCK[ecIdx][v];
        int numShortBlocks = numBlocks - (totalCw % numBlocks);
        int shortBlockTotalLen = totalCw / numBlocks;
        int shortDataLen = shortBlockTotalLen - ecLen;

        byte[][] dataBlocks = new byte[numBlocks][];
        byte[][] ecBlocks = new byte[numBlocks][];
        for (int b = 0; b < numBlocks; b++) {
            dataBlocks[b] = new byte[shortDataLen + (b < numShortBlocks ? 0 : 1)];
            ecBlocks[b] = new byte[ecLen];
        }

        int inIdx = 0;
        int maxDataLen = shortDataLen + (numShortBlocks < numBlocks ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    dataBlocks[b][i] = rawCw[inIdx++];
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                ecBlocks[b][i] = rawCw[inIdx++];
            }
        }

        // Reed-Solomon error correction per block
        int totalDataCw = totalCw - numBlocks * ecLen;
        byte[] correctedData = new byte[totalDataCw];
        int outPos = 0;
        for (int b = 0; b < numBlocks; b++) {
            int dLen = dataBlocks[b].length;
            int[] block = new int[dLen + ecLen];
            for (int i = 0; i < dLen; i++) block[i] = dataBlocks[b][i] & 0xFF;
            for (int i = 0; i < ecLen; i++) block[dLen + i] = ecBlocks[b][i] & 0xFF;
            if (!reedSolomonCorrect(block, ecLen)) {
                return null;
            }
            for (int i = 0; i < dLen; i++) {
                correctedData[outPos++] = (byte) block[i];
            }
        }

        return decodeBitStream(correctedData, v);
    }

    private static int decodeFormatInfo(int fmt1, int fmt2) {
        int bestData = -1;
        int bestDist = 4; // Max Hamming distance = 3
        for (int data = 0; data < 32; data++) {
            int rem = data;
            for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
            int validCode = ((data << 10) | rem) ^ 0x5412;
            int d1 = Integer.bitCount(fmt1 ^ validCode);
            if (d1 < bestDist) {
                bestDist = d1;
                bestData = data;
            }
            int d2 = Integer.bitCount(fmt2 ^ validCode);
            if (d2 < bestDist) {
                bestDist = d2;
                bestData = data;
            }
        }
        return bestData;
    }

    private static boolean[][] buildFunctionMask(int v, int size) {
        boolean[][] fn = new boolean[size][size];
        markFinderFn(fn, 3, 3);
        markFinderFn(fn, size - 4, 3);
        markFinderFn(fn, 3, size - 4);
        for (int i = 0; i < size; i++) {
            fn[6][i] = true;
            fn[i][6] = true;
        }
        int[] align = ALIGNMENT_CENTERS[v];
        for (int ar : align) {
            for (int ac : align) {
                if ((ar == 6 && ac == 6) || (ar == 6 && ac == size - 7) || (ar == size - 7 && ac == 6)) continue;
                for (int dr = -2; dr <= 2; dr++) {
                    for (int dc = -2; dc <= 2; dc++) fn[ar + dr][ac + dc] = true;
                }
            }
        }
        for (int i = 0; i <= 8; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
        for (int i = 0; i < 8; i++) {
            fn[8][size - 1 - i] = true;
            fn[size - 1 - i][8] = true;
        }
        fn[size - 8][8] = true;
        if (v >= 7) {
            for (int i = 0; i < 18; i++) {
                int a = size - 11 + (i % 3);
                int c = i / 3;
                fn[c][a] = true;
                fn[a][c] = true;
            }
        }
        return fn;
    }

    private static void markFinderFn(boolean[][] fn, int cx, int cy) {
        int size = fn.length;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) fn[y][x] = true;
            }
        }
    }

    private static boolean maskBit(int mask, int r, int c) {
        switch (mask) {
            case 0: return (r + c) % 2 == 0;
            case 1: return r % 2 == 0;
            case 2: return c % 3 == 0;
            case 3: return (r + c) % 3 == 0;
            case 4: return (r / 2 + c / 3) % 2 == 0;
            case 5: return (r * c) % 2 + (r * c) % 3 == 0;
            case 6: return ((r * c) % 2 + (r * c) % 3) % 2 == 0;
            default: return ((r + c) % 2 + (r * c) % 3) % 2 == 0;
        }
    }

    // ==================== GF(256) REED-SOLOMON ERROR CORRECTION ====================

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static int gfInv(int a) {
        return GF_EXP[255 - GF_LOG[a]];
    }

    private static boolean reedSolomonCorrect(int[] cw, int ecLen) {
        int n = cw.length;
        int[] syndromes = new int[ecLen];
        boolean hasError = false;
        for (int i = 0; i < ecLen; i++) {
            int eval = 0;
            int root = GF_EXP[i];
            for (int j = 0; j < n; j++) {
                eval = gfMul(eval, root) ^ cw[j];
            }
            syndromes[i] = eval;
            if (eval != 0) hasError = true;
        }
        if (!hasError) return true;

        // Berlekamp-Massey algorithm -> error locator polynomial sigma(x), sigma[0] = 1
        int[] sigma = new int[ecLen + 1];
        int[] prev = new int[ecLen + 1];
        sigma[0] = 1;
        prev[0] = 1;
        int L = 0;
        int m = 1;
        int bVal = 1;

        for (int r = 0; r < ecLen; r++) {
            int disc = syndromes[r];
            for (int i = 1; i <= L; i++) {
                disc ^= gfMul(sigma[i], syndromes[r - i]);
            }
            if (disc == 0) {
                m++;
            } else {
                int[] tmp = sigma.clone();
                int coef = gfMul(disc, gfInv(bVal));
                for (int i = 0; i + m <= ecLen; i++) {
                    sigma[i + m] ^= gfMul(coef, prev[i]);
                }
                if (2 * L <= r) {
                    L = r + 1 - L;
                    prev = tmp;
                    bVal = disc;
                    m = 1;
                } else {
                    m++;
                }
            }
        }

        if (L > ecLen / 2) return false;

        // Chien search: find roots of sigma(X^-1) = 0 -> error positions
        List<Integer> errLocations = new ArrayList<>(); // power k = n - 1 - index
        for (int idx = 0; idx < n; idx++) {
            int power = n - 1 - idx;
            int xInv = GF_EXP[(255 - (power % 255)) % 255];
            int eval = 1;
            int xInvPow = 1;
            for (int i = 1; i <= L; i++) {
                xInvPow = gfMul(xInvPow, xInv);
                eval ^= gfMul(sigma[i], xInvPow);
            }
            if (eval == 0) {
                errLocations.add(idx);
            }
        }
        if (errLocations.size() != L) return false;

        // Error evaluator polynomial omega(x) = S(x) * sigma(x) mod x^ecLen
        int[] omega = new int[ecLen];
        for (int i = 0; i < ecLen; i++) {
            int sum = 0;
            for (int j = 0; j <= Math.min(i, L); j++) {
                sum ^= gfMul(syndromes[i - j], sigma[j]);
            }
            omega[i] = sum;
        }

        // Forney's algorithm
        for (int posIdx : errLocations) {
            int power = n - 1 - posIdx;
            int xInv = GF_EXP[(255 - (power % 255)) % 255];

            int num = 0;
            int xInvPow = 1;
            for (int i = 0; i < ecLen; i++) {
                num ^= gfMul(omega[i], xInvPow);
                xInvPow = gfMul(xInvPow, xInv);
            }

            // Formal derivative sigma'(xInv) in GF(2^m): odd terms only!
            int den = 0;
            int xInvSq = gfMul(xInv, xInv);
            int curPow = 1;
            for (int i = 1; i <= L; i += 2) {
                den ^= gfMul(sigma[i], curPow);
                curPow = gfMul(curPow, xInvSq);
            }
            if (den == 0) return false;

            int errMag = gfMul(num, gfInv(den));
            cw[posIdx] ^= errMag;
        }

        // Verify all syndromes are now zero
        for (int i = 0; i < ecLen; i++) {
            int eval = 0;
            int root = GF_EXP[i];
            for (int j = 0; j < n; j++) eval = gfMul(eval, root) ^ cw[j];
            if (eval != 0) return false;
        }
        return true;
    }

    // ==================== BIT STREAM SEGMENT PARSER ====================

    private static String decodeBitStream(byte[] bytes, int v) {
        BitReader br = new BitReader(bytes);
        StringBuilder sb = new StringBuilder();
        Charset curCharset = StandardCharsets.UTF_8;

        while (br.available() >= 4) {
            int mode = br.readBits(4);
            if (mode == 0b0000) { // Terminator
                break;
            } else if (mode == 0b0111) { // ECI
                int b1 = br.readBits(8);
                int eci = b1;
                if ((b1 & 0x80) == 0) {
                    eci = b1 & 0x7F;
                } else if ((b1 & 0xC0) == 0x80) {
                    eci = ((b1 & 0x3F) << 8) | br.readBits(8);
                } else if ((b1 & 0xE0) == 0xC0) {
                    eci = ((b1 & 0x1F) << 16) | br.readBits(16);
                }
                if (eci == 26) curCharset = StandardCharsets.UTF_8;
                else if (eci == 3 || eci == 1) curCharset = StandardCharsets.ISO_8859_1;
            } else if (mode == 0b0100) { // Byte mode
                int countBits = v <= 9 ? 8 : 16;
                if (br.available() < countBits) return null;
                int count = br.readBits(countBits);
                if (br.available() < count * 8) return null;
                ByteArrayOutputStream baos = new ByteArrayOutputStream(count);
                for (int i = 0; i < count; i++) {
                    baos.write(br.readBits(8));
                }
                sb.append(new String(baos.toByteArray(), curCharset));
            } else if (mode == 0b0010) { // Alphanumeric
                int countBits = v <= 9 ? 9 : 11;
                if (br.available() < countBits) return null;
                int count = br.readBits(countBits);
                while (count > 1) {
                    if (br.available() < 11) return null;
                    int v2 = br.readBits(11);
                    sb.append(ALPHANUM_CHARS[v2 / 45]);
                    sb.append(ALPHANUM_CHARS[v2 % 45]);
                    count -= 2;
                }
                if (count == 1) {
                    if (br.available() < 6) return null;
                    sb.append(ALPHANUM_CHARS[br.readBits(6)]);
                }
            } else if (mode == 0b0001) { // Numeric
                int countBits = v <= 9 ? 10 : 12;
                if (br.available() < countBits) return null;
                int count = br.readBits(countBits);
                while (count >= 3) {
                    if (br.available() < 10) return null;
                    int n3 = br.readBits(10);
                    if (n3 >= 1000) return null;
                    sb.append((char) ('0' + (n3 / 100)));
                    sb.append((char) ('0' + ((n3 / 10) % 10)));
                    sb.append((char) ('0' + (n3 % 10)));
                    count -= 3;
                }
                if (count == 2) {
                    if (br.available() < 7) return null;
                    int n2 = br.readBits(7);
                    if (n2 >= 100) return null;
                    sb.append((char) ('0' + (n2 / 10)));
                    sb.append((char) ('0' + (n2 % 10)));
                } else if (count == 1) {
                    if (br.available() < 4) return null;
                    int n1 = br.readBits(4);
                    if (n1 >= 10) return null;
                    sb.append((char) ('0' + n1));
                }
            } else {
                break;
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private static class BitReader {
        private final byte[] data;
        private int bitOffset = 0;

        BitReader(byte[] data) {
            this.data = data;
        }

        int available() {
            return data.length * 8 - bitOffset;
        }

        int readBits(int n) {
            int res = 0;
            for (int i = 0; i < n; i++) {
                int byteIdx = bitOffset >>> 3;
                int bitInByte = 7 - (bitOffset & 7);
                int bit = (data[byteIdx] >>> bitInByte) & 1;
                res = (res << 1) | bit;
                bitOffset++;
            }
            return res;
        }
    }
}
