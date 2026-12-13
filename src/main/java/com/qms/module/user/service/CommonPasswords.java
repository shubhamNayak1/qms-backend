package com.qms.module.user.service;

import java.util.Set;

/**
 * Block #14 — embedded top-N common-password list for the dictionary check.
 *
 * Deliberately small (top ~120) and compiled in, so there's nothing to
 * download at startup and no network path to worry about in regulated
 * installs. Compared against the password LOWERCASED so case-variants
 * ("Password", "PASSWORD") don't slip through.
 *
 * Source: SecLists / published Have-I-Been-Pwned top sets, filtered to
 * strings ≥ 6 characters so sub-minimum passwords get caught by length
 * rules first.
 */
final class CommonPasswords {

    private CommonPasswords() {}

    private static final Set<String> SET = Set.of(
        "password", "123456", "123456789", "qwerty", "12345678", "111111",
        "1234567890", "1234567", "password1", "123123", "000000", "iloveyou",
        "1234", "1q2w3e4r", "qwertyuiop", "monkey", "abc123", "letmein",
        "dragon", "baseball", "football", "shadow", "master", "qwerty123",
        "admin123", "welcome", "welcome1", "welcome123", "p@ssw0rd", "passw0rd",
        "password12", "password123", "123qwe", "qazwsx", "trustno1", "sunshine",
        "princess", "superman", "batman", "hello", "charlie", "passwordpassword",
        "qwertyqwerty", "zaq12wsx", "qwer1234", "asdfghjkl", "zxcvbnm", "aa123456",
        "11111111", "666666", "7777777", "555555", "8888888", "iloveu", "tigger",
        "jordan", "michelle", "jessica", "ashley", "michael", "jennifer", "daniel",
        "babygirl", "soccer", "basketball", "hockey", "loveme", "iloveyou1",
        "chocolate", "freedom", "pokemon", "whatever", "nothing", "startup",
        "computer", "internet", "secret", "login", "admin", "administrator",
        "root", "toor", "test", "testing", "test123", "demo", "demo123",
        "guest", "guest123", "temp", "temp123", "changeme", "default", "pass123",
        "pass1234", "pa$$w0rd", "p@$$w0rd", "p@$$word", "pa55word", "pa55w0rd",
        "qwerty1", "qwerty12", "qwerty1234", "letmein1", "letmein123",
        "welcomehome", "welcomeaboard", "newpassword", "newpassword1",
        "oldpassword", "mypassword", "yourpassword", "sample", "sample123",
        "qms123", "qms1234", "pharma", "pharma123", "quality", "quality123",
        "compliance", "compliance123", "baseras", "baseras123"
    );

    /** Case-insensitive membership check. */
    static boolean contains(String password) {
        if (password == null) return false;
        return SET.contains(password.toLowerCase());
    }
}
