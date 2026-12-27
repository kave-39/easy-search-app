package ir.sabok.search;

import java.util.Locale;

/** Matches a typed query against an app name, including Persian typing of Latin names. */
final class Matcher {
    static final int NONE = 99;

    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک')
                .replace("\u200c", " ").trim();
    }

    /** Lower is better. Both arguments must already be normalized. */
    static int score(String name, String key, String q, String qKey) {
        if (q.length() == 0) return 0;
        if (name.startsWith(q)) return 0;
        if (name.contains(" " + q)) return 1;
        if (name.replace(" ", "").contains(q.replace(" ", ""))) return 2;
        if (qKey.length() > 0 && isPersian(q)) {
            if (key.startsWith(qKey)) return 3;
            if (key.contains(" " + qKey)) return 4;
        }
        return NONE;
    }

    static boolean isPersian(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0600' && c <= '\u06ff') return true;
        }
        return false;
    }

    /** Consonant skeleton of each word, e.g. "whatsapp" and "واتساپ" both give "vtsp". */
    static String key(String name) {
        StringBuilder out = new StringBuilder();
        for (String w : name.split(" +")) {
            String k = isPersian(w) ? persian(w) : latin(w);
            if (k.length() == 0) continue;
            if (out.length() > 0) out.append(' ');
            out.append(k);
        }
        return out.toString();
    }

    private static String latin(String w) {
        w = w.replace("chr", "kr").replace("ph", "f").replace("wh", "v")
             .replace("sh", "x").replace("ch", "C").replace("ck", "k")
             .replace("ce", "se").replace("ci", "si").replace("cy", "sy");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == 'C') c = 'c';
            else if (c == 'c' || c == 'q') c = 'k';
            else if (c == 'w') c = 'v';
            else if (c == 'j') c = 'g';
            if ("aeiou".indexOf(c) >= 0 || (c == 'y' && i > 0)) continue;
            add(b, c);
        }
        return b.toString();
    }

    private static String persian(String w) {
        final String from = "بپتطثسصجچحهخدذزضظرژشغگفقکلمن";
        final String to   = "bpttsssgchhxddzzzrgxggfkklmn";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == 'و') { if (i == 0) add(b, 'v'); continue; }
            if (c == 'ی') { if (i == 0 && w.length() > 1 && w.charAt(1) != 'ن') add(b, 'y'); continue; }
            if (c == 'ه' && i == w.length() - 1 && i > 0) continue;
            int n = from.indexOf(c);
            if (n >= 0) add(b, to.charAt(n));
        }
        return b.toString();
    }

    private static void add(StringBuilder b, char c) {
        if (b.length() == 0 || b.charAt(b.length() - 1) != c) b.append(c);
    }
}
