package com.tunelab.musictag;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LRC 歌词小工具。
 * <p>
 * 支持两种写法：
 * 普通 LRC：{@code [mm:ss.xx]一句}
 * 逐字（A2 增强）：{@code [mm:ss.xx]<mm:ss.xx>字<mm:ss.xx>字} —— Salt Player 等播放器会按字滚动上色。
 */
public class LrcUtil {

    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD = Pattern.compile("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>");

    public static String formatTime(long ms) {
        if (ms < 0) ms = 0;
        long totalCs = ms / 10;
        long cs = totalCs % 100;
        long s = (totalCs / 100) % 60;
        long m = totalCs / 6000;
        return String.format("%02d:%02d.%02d", m, s, cs);
    }

    /** 播放器用的短时间：mm:ss。 */
    public static String shortTime(long ms) {
        if (ms < 0) ms = 0;
        long sec = ms / 1000;
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    /** 把歌词里所有时间标签整体平移 deltaMs 毫秒（行标签和逐字标签一起移）。 */
    public static String offsetAll(String text, int deltaMs) {
        if (text == null) return "";
        String s = offsetTags(text, TIME, deltaMs, '[', ']');
        return offsetTags(s, WORD, deltaMs, '<', '>');
    }

    private static String offsetTags(String text, Pattern p, int deltaMs, char open, char close) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            long ms = toMillis(m);
            if (ms >= 0) {
                ms = Math.max(0, ms + deltaMs);
                m.appendReplacement(sb, Matcher.quoteReplacement(open + formatTime(ms) + close));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static long toMillis(Matcher m) {
        return toMillis(m.group(1), m.group(2), m.group(3));
    }

    private static long toMillis(String minS, String secS, String frac) {
        try {
            int min = Integer.parseInt(minS);
            int sec = Integer.parseInt(secS);
            int ms = 0;
            if (frac != null) {
                if (frac.length() == 1) ms = Integer.parseInt(frac) * 100;
                else if (frac.length() == 2) ms = Integer.parseInt(frac) * 10;
                else ms = Integer.parseInt(frac);
            }
            return min * 60000L + sec * 1000L + ms;
        } catch (Exception e) {
            return -1;
        }
    }

    /** 一个字的时间片。 */
    public static class Word {
        public long time;
        public String text = "";

        public Word() {
        }

        public Word(long t, String s) {
            time = t;
            text = s == null ? "" : s;
        }
    }

    /** 一行歌词：time < 0 表示还没有时间轴。 */
    public static class Line {
        public long time = -1;
        public String text = "";
        public List<Word> words = new ArrayList<Word>();

        public boolean hasTime() {
            return time >= 0;
        }

        public boolean hasWords() {
            return words != null && !words.isEmpty();
        }
    }

    /** 把 LRC 文本拆成逐句，保留原有顺序与逐字时间。 */
    public static List<Line> parseLines(String text) {
        List<Line> out = new ArrayList<Line>();
        if (text == null) return out;
        String[] arr = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (String raw : arr) {
            Line l = new Line();
            Matcher m = TIME.matcher(raw);
            String body;
            if (m.find()) {
                l.time = toMillis(m);
                body = raw.substring(m.end()).trim();
            } else {
                body = raw.trim();
            }
            Matcher w = WORD.matcher(body);
            StringBuilder plain = new StringBuilder();
            int last = 0;
            List<Long> times = new ArrayList<Long>();
            List<Integer> starts = new ArrayList<Integer>();
            List<Integer> ends = new ArrayList<Integer>();
            while (w.find()) {
                plain.append(body, last, w.start());
                last = w.end();
                times.add(toMillis(w));
                starts.add(w.start());
                ends.add(w.end());
            }
            plain.append(body.substring(last));
            for (int i = 0; i < times.size(); i++) {
                int segStart = ends.get(i);
                int segEnd = (i + 1 < starts.size()) ? starts.get(i + 1) : body.length();
                String seg = segStart <= segEnd ? body.substring(segStart, segEnd) : "";
                l.words.add(new Word(times.get(i), seg));
            }
            l.text = plain.toString().trim();
            if (l.text.isEmpty() && l.time < 0) continue;
            out.add(l);
        }
        return out;
    }

    /** 逐句拼回 LRC 文本；有逐字时间就输出 A2 增强格式。 */
    public static String buildLines(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        if (lines == null) return "";
        for (Line l : lines) {
            String t = l.text == null ? "" : l.text.trim();
            if (t.isEmpty() && !l.hasTime() && !l.hasWords()) continue;
            if (l.hasTime()) sb.append('[').append(formatTime(l.time)).append(']');
            if (l.hasWords()) {
                for (Word w : l.words) {
                    sb.append('<').append(formatTime(w.time)).append('>').append(w.text);
                }
            } else {
                sb.append(t);
            }
            sb.append('\n');
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') sb.setLength(sb.length() - 1);
        return sb.toString();
    }

    /** 单句整体平移：行时间和逐字时间一起动。 */
    public static void shiftLine(Line l, long deltaMs) {
        if (l == null || deltaMs == 0) return;
        if (l.hasTime()) l.time = Math.max(0, l.time + deltaMs);
        if (l.hasWords()) {
            for (Word w : l.words) w.time = Math.max(0, w.time + deltaMs);
        }
    }

    /** 整段文本里最靠后的时间（毫秒），没有时间轴返回 -1。 */
    public static long lastTime(String text) {
        long last = -1;
        String s = text == null ? "" : text;
        Matcher m = TIME.matcher(s);
        while (m.find()) {
            long t = toMillis(m);
            if (t > last) last = t;
        }
        Matcher w = WORD.matcher(s);
        while (w.find()) {
            long t = toMillis(w);
            if (t > last) last = t;
        }
        return last;
    }

    public static int countTimestamps(String text) {
        if (text == null) return 0;
        Matcher m = TIME.matcher(text);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** 有逐字标签的句子数。 */
    public static int countWordLines(String text) {
        if (text == null || text.isEmpty()) return 0;
        int n = 0;
        String[] arr = text.split("\n");
        for (String raw : arr) {
            if (WORD.matcher(raw).find()) n++;
        }
        return n;
    }

    public static boolean hasWordTags(String text) {
        return text != null && WORD.matcher(text).find();
    }

    /** 去掉时间标签，得到纯歌词文本。 */
    public static String stripTimestamps(String text) {
        if (text == null) return "";
        String s = WORD.matcher(text).replaceAll("");
        return TIME.matcher(s).replaceAll("");
    }

    /** 去掉逐字标签。 */
    public static String stripWordTags(String text) {
        if (text == null) return "";
        return WORD.matcher(text).replaceAll("");
    }

    /** 保存前清理：去掉行尾空格、连续空行压缩为一行。 */
    public static String tidy(String text) {
        if (text == null) return "";
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder sb = new StringBuilder();
        boolean lastBlank = false;
        for (String line : lines) {
            String l = line.replaceAll("[ \\t]+$", "");
            boolean blank = l.trim().isEmpty();
            if (blank && lastBlank) continue;
            sb.append(l).append('\n');
            lastBlank = blank;
        }
        String out = sb.toString();
        while (out.endsWith("\n")) out = out.substring(0, out.length() - 1);
        return out;
    }

    /**
     * 网易云的逐字歌词（yrc）转成标准 A2 增强 LRC。
     * <p>
     * yrc 一行长这样：{@code [24040,2420](24040,180,0)又(24220,170,0)似}，
     * 方括号是这一句的起止毫秒，后面每组括号里第一个数是这个字的绝对毫秒。
     */
    public static String yrcToLrc(String yrc) {
        if (yrc == null || yrc.trim().isEmpty()) return "";
        Pattern head = Pattern.compile("^\\[(\\d+),(\\d+)\\]");
        Pattern cell = Pattern.compile("\\((\\d+),(\\d+),(-?\\d+)\\)");
        StringBuilder out = new StringBuilder();
        String[] rows = yrc.replace("\r\n", "\n").split("\n");
        for (String raw : rows) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            Matcher h = head.matcher(s);
            if (!h.find()) continue;
            long lineStart;
            try {
                lineStart = Long.parseLong(h.group(1));
            } catch (Exception e) {
                continue;
            }
            String rest = s.substring(h.end());
            Matcher c = cell.matcher(rest);
            List<Long> times = new ArrayList<Long>();
            List<Integer> starts = new ArrayList<Integer>();
            List<Integer> ends = new ArrayList<Integer>();
            StringBuilder plain = new StringBuilder();
            int last = 0;
            while (c.find()) {
                plain.append(rest, last, c.start());
                last = c.end();
                try {
                    times.add(Long.parseLong(c.group(1)));
                } catch (Exception e) {
                    times.add(lineStart);
                }
                starts.add(c.start());
                ends.add(c.end());
            }
            plain.append(rest.substring(last));
            if (times.isEmpty()) {
                String t = plain.toString().trim();
                if (t.isEmpty()) continue;
                out.append('[').append(formatTime(lineStart)).append(']').append(t).append('\n');
                continue;
            }
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(formatTime(lineStart)).append(']');
            for (int i = 0; i < times.size(); i++) {
                int segStart = ends.get(i);
                int segEnd = (i + 1 < starts.size()) ? starts.get(i + 1) : rest.length();
                String seg = segStart <= segEnd ? rest.substring(segStart, segEnd) : "";
                if (seg.trim().isEmpty() && i + 1 == times.size()) continue;
                sb.append('<').append(formatTime(times.get(i))).append('>').append(seg);
            }
            out.append(sb.toString().trim()).append('\n');
        }
        return out.toString().trim();
    }
}