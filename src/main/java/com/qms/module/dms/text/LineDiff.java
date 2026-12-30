package com.qms.module.dms.text;

import java.util.ArrayList;
import java.util.List;

/** What changed between two texts, line by line (Myers' shortest edit script). */
public final class LineDiff {

    public enum Kind { SAME, REMOVED, ADDED }
    public record Line(Kind kind, String text) {}

    /** Beyond this many changes the texts count as different altogether. */
    private static final int MAX_EDITS = 2500;

    private LineDiff() {}

    public static List<Line> of(List<String> a, List<String> b) {
        int start = 0, endA = a.size(), endB = b.size();
        while (start < endA && start < endB && a.get(start).equals(b.get(start))) start++;
        while (endA > start && endB > start && a.get(endA - 1).equals(b.get(endB - 1))) { endA--; endB--; }
        List<Line> out = new ArrayList<>();
        a.subList(0, start).forEach(l -> out.add(new Line(Kind.SAME, l)));
        out.addAll(middle(a.subList(start, endA), b.subList(start, endB)));
        a.subList(endA, a.size()).forEach(l -> out.add(new Line(Kind.SAME, l)));
        return out;
    }

    private static List<Line> middle(List<String> a, List<String> b) {
        int n = a.size(), m = b.size(), most = Math.min(n + m, MAX_EDITS), zero = most + 1;
        int[] v = new int[2 * most + 3];
        List<int[]> trace = new ArrayList<>();
        for (int d = 0; d <= most; d++) {
            trace.add(java.util.Arrays.copyOfRange(v, zero - d - 1, zero + d + 2));
            for (int k = -d; k <= d; k += 2) {
                int x = k == -d || (k != d && v[zero + k - 1] < v[zero + k + 1]) ? v[zero + k + 1] : v[zero + k - 1] + 1;
                while (x < n && x - k < m && a.get(x).equals(b.get(x - k))) x++;
                v[zero + k] = x;
                if (x >= n && x - k >= m) return walkBack(a, b, trace, d);
            }
        }
        List<Line> out = new ArrayList<>();
        a.forEach(l -> out.add(new Line(Kind.REMOVED, l)));
        b.forEach(l -> out.add(new Line(Kind.ADDED, l)));
        return out;
    }

    private static List<Line> walkBack(List<String> a, List<String> b, List<int[]> trace, int edits) {
        java.util.ArrayDeque<Line> out = new java.util.ArrayDeque<>();
        int x = a.size(), y = b.size();
        for (int d = edits; d >= 0; d--) {
            int[] v = trace.get(d);   // v[k + d + 1] is the furthest x on diagonal k before step d
            int k = x - y;
            int from = k == -d || (k != d && v[k - 1 + d + 1] < v[k + 1 + d + 1]) ? k + 1 : k - 1;
            int px = d == 0 ? 0 : v[from + d + 1], py = d == 0 ? 0 : px - from;
            while (x > px && y > py) { out.addFirst(new Line(Kind.SAME, a.get(--x))); y--; }
            if (d == 0) break;
            if (x == px) out.addFirst(new Line(Kind.ADDED, b.get(--y))); else out.addFirst(new Line(Kind.REMOVED, a.get(--x)));
        }
        return new ArrayList<>(out);
    }
}
