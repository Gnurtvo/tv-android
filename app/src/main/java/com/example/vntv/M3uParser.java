package com.example.vntv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Đọc danh sách phát M3U / M3U8 (định dạng IPTV phổ biến). */
public final class M3uParser {

    private M3uParser() {}

    public static List<Channel> parse(String text) throws IOException {
        List<Channel> out = new ArrayList<>();
        if (text == null) return out;

        Set<String> seen = new HashSet<>();
        BufferedReader r = new BufferedReader(new StringReader(text));
        String line;
        String name = null;
        String group = "";
        boolean first = true;

        while ((line = r.readLine()) != null) {
            if (first) {
                first = false;
                if (line.startsWith("﻿")) line = line.substring(1); // bỏ BOM
            }
            line = line.trim();
            if (line.isEmpty()) continue;

            if (line.startsWith("#EXTINF")) {
                name = extractName(line);
                group = attr(line, "group-title");
            } else if (line.startsWith("#")) {
                continue;
            } else if (line.startsWith("http://") || line.startsWith("https://")) {
                if (name == null || name.isEmpty()) name = line;
                if (seen.add(line)) out.add(new Channel(name, line, group));
                name = null;
                group = "";
            }
        }
        return out;
    }

    private static String extractName(String line) {
        int q = line.lastIndexOf('"');
        int comma = line.indexOf(',', q >= 0 ? q : 0);
        if (comma < 0) return "";
        return line.substring(comma + 1).trim();
    }

    private static String attr(String line, String key) {
        String token = key + "=\"";
        int s = line.indexOf(token);
        if (s < 0) return "";
        s += token.length();
        int e = line.indexOf('"', s);
        return e < 0 ? "" : line.substring(s, e).trim();
    }
}
