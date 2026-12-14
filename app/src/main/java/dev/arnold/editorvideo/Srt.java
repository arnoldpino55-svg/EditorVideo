package dev.arnold.editorvideo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Srt {
    static final class Cue {
        long start, end;
        String text;
        Cue(long s, long e, String t) { start = s; end = e; text = t; }
    }

    static String ts(long ms) {
        if (ms < 0) ms = 0;
        long h = ms / 3600000, m = (ms / 60000) % 60, s = (ms / 1000) % 60, x = ms % 1000;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, x);
    }

    static String format(List<Cue> cues) {
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (Cue c : cues) {
            sb.append(i++).append('\n')
              .append(ts(c.start)).append(" --> ").append(ts(c.end)).append('\n')
              .append(c.text.trim()).append("\n\n");
        }
        return sb.toString();
    }

    private static final Pattern TIME = Pattern.compile(
            "(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)");

    private static long ms(Matcher m, int g) {
        return Long.parseLong(m.group(g)) * 3600000L + Long.parseLong(m.group(g + 1)) * 60000L
                + Long.parseLong(m.group(g + 2)) * 1000L + Long.parseLong(m.group(g + 3));
    }

    static List<Cue> parse(String s) {
        ArrayList<Cue> out = new ArrayList<>();
        String[] lines = s.replace("\r", "").split("\n");
        Cue cur = null;
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            Matcher m = TIME.matcher(line);
            if (m.find()) {
                if (cur != null) { cur.text = text.toString().trim(); if (!cur.text.isEmpty()) out.add(cur); }
                cur = new Cue(ms(m, 1), ms(m, 5), "");
                text.setLength(0);
            } else if (cur != null) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.matches("\\d+") && text.length() > 0) continue; // número del siguiente bloque
                if (t.matches("\\d+") && text.length() == 0) { text.append(t); continue; }
                if (text.length() > 0) text.append('\n');
                text.append(t);
            }
        }
        if (cur != null) { cur.text = text.toString().trim(); if (!cur.text.isEmpty()) out.add(cur); }
        return out;
    }
}
