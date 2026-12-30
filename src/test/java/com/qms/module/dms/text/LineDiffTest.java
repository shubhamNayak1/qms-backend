package com.qms.module.dms.text;

import com.qms.module.dms.type.VersionScheme;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class LineDiffTest {

    private static String diff(String a, String b) {
        return LineDiff.of(List.of(a.split("")), List.of(b.split(""))).stream()
                .map(l -> (l.kind() == LineDiff.Kind.SAME ? "" : l.kind() == LineDiff.Kind.ADDED ? "+" : "-") + l.text()).collect(Collectors.joining());
    }

    @Test
    void namesTheChangedLines() {
        assertThat(diff("abc", "abc")).isEqualTo("abc");
        assertThat(diff("abcd", "abxd")).isIn("ab-c+xd", "ab+x-cd");
        assertThat(diff("abc", "xabcy")).isEqualTo("+xabc+y");
        assertThat(diff("abcde", "ace")).isEqualTo("a-bc-de");
    }

    /** Both texts can be put together again from any result, and it is as short as it can be. */
    @Test
    void neverLosesALine() {
        Random random = new Random(7);
        for (int round = 0; round < 400; round++) {
            List<String> a = lines(random), b = lines(random);
            List<LineDiff.Line> d = LineDiff.of(a, b);
            assertThat(d.stream().filter(l -> l.kind() != LineDiff.Kind.ADDED).map(LineDiff.Line::text).toList()).isEqualTo(a);
            assertThat(d.stream().filter(l -> l.kind() != LineDiff.Kind.REMOVED).map(LineDiff.Line::text).toList()).isEqualTo(b);
            assertThat(d.stream().filter(l -> l.kind() == LineDiff.Kind.SAME).count()).isEqualTo(common(a, b));
        }
    }

    @Test
    void leavesOutWhatDidNotChange() {
        List<String> a = new ArrayList<>(), b;
        for (int i = 0; i < 20; i++) a.add("line " + i);
        b = new ArrayList<>(a);
        b.set(10, "changed");
        assertThat(DocumentTextService.shorten(LineDiff.of(a, b)).stream().map(DocumentTextService.Line::kind).toList())
                .containsExactly("GAP", "SAME", "SAME", "REMOVED", "ADDED", "SAME", "SAME", "GAP");
    }

    @Test
    void versionsAreNamedByTheirScheme() {
        assertThat(VersionScheme.LETTER.label(1, 0) + VersionScheme.LETTER.label(26, 0) + VersionScheme.LETTER.label(27, 0)).isEqualTo("AZAA");
        assertThat(VersionScheme.LETTER.parse("ab")).containsExactly(28, 0);
        assertThat(VersionScheme.WHOLE.label(3, 0)).isEqualTo("3");
        assertThat(VersionScheme.DECIMAL.parse("4")).containsExactly(4, 0);
    }

    private static List<String> lines(Random r) { return r.ints(r.nextInt(14), 0, 4).mapToObj(String::valueOf).toList(); }

    private static long common(List<String> a, List<String> b) {
        int[][] t = new int[a.size() + 1][b.size() + 1];
        for (int i = 1; i <= a.size(); i++) for (int j = 1; j <= b.size(); j++)
            t[i][j] = a.get(i - 1).equals(b.get(j - 1)) ? t[i - 1][j - 1] + 1 : Math.max(t[i - 1][j], t[i][j - 1]);
        return t[a.size()][b.size()];
    }
}
