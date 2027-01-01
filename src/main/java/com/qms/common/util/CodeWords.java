package com.qms.common.util;

import java.util.regex.Pattern;

/** Stored codes as people read them: PENDING_REVIEW → "Pending review". Text a person typed is left alone. */
public final class CodeWords {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9]*(_[A-Z0-9]+)*");

    private CodeWords() {}

    /** Only for values that are codes; a batch number in capitals would be changed too. */
    public static String of(Object value) {
        String code = value == null ? "" : value.toString().strip();
        if (!CODE.matcher(code).matches() || code.length() < 3) return code;
        if (code.equals("EFFECTIVENESS_FAILED")) return "Not effective";
        String s = code.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        return s.replaceAll("(?i)\\bcapa\\b", "CAPA").replaceAll("\\bqa\\b", "QA")
                .replaceAll("\\bhod\\b", "HOD").replaceAll("\\bra\\b", "RA");
    }
}
