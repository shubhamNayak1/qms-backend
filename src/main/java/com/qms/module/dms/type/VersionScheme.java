package com.qms.module.dms.type;

import com.qms.common.exception.AppException;

/** How the versions of a document type are named. Inside, every version is a major and a minor number. */
public enum VersionScheme {
    /** 1.0, 1.1, 2.0 */
    DECIMAL {
        @Override public String label(int major, int minor) { return major + "." + minor; }
        @Override public int[] parse(String s) {
            if (!s.matches("\\d{1,4}(\\.\\d{1,4})?")) throw bad(s, "like 1.0");
            String[] p = s.split("\\.");
            return new int[]{Integer.parseInt(p[0]), p.length > 1 ? Integer.parseInt(p[1]) : 0};
        }
    },
    /** 1, 2, 3 */
    WHOLE {
        @Override public String label(int major, int minor) { return String.valueOf(major); }
        @Override public int[] parse(String s) {
            if (!s.matches("\\d{1,4}")) throw bad(s, "like 1 or 2");
            return new int[]{Integer.parseInt(s), 0};
        }
    },
    /** A, B, … Z, AA */
    LETTER {
        @Override public String label(int major, int minor) {
            StringBuilder out = new StringBuilder();
            for (int n = major; n > 0; n = (n - 1) / 26) out.insert(0, (char) ('A' + (n - 1) % 26));
            return out.toString();
        }
        @Override public int[] parse(String s) {
            if (!s.matches("[A-Za-z]{1,2}")) throw bad(s, "like A or B");
            int n = 0;
            for (char c : s.toUpperCase(java.util.Locale.ROOT).toCharArray()) n = n * 26 + (c - 'A' + 1);
            return new int[]{n, 0};
        }
    };

    public abstract String label(int major, int minor);
    /** Major and minor number of a version someone typed. */
    public abstract int[] parse(String version);

    private static AppException bad(String s, String like) { return AppException.badRequest("\"" + s + "\" is no version of this type. Write it " + like + "."); }
}
