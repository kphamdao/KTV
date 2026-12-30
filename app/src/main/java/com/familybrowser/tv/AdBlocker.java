package com.familybrowser.tv;

import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Knows which addresses serve ads, and which parts of pages are ad boxes. */
final class AdBlocker {
    // All null until loaded; until then nothing is blocked.
    private volatile long[] domains, thirdParty, popups;
    private volatile Set<String> genericBoxes;       // ".ad-banner", "#ad_top"
    private volatile String[] siteBoxes;             // sorted lines "domain<TAB>selector"
    private volatile List<Shim> shims;

    private static final class Shim {
        String host, path;
        byte[] script;
    }

    /** Reads everything on a background thread. */
    void load(AssetManager assets) {
        new Thread(() -> {
            try {
                domains = hashes(assets, "adblock_domains.txt");
                thirdParty = hashes(assets, "adblock_third_party.txt");
                popups = hashes(assets, "adblock_popup.txt");
                List<Shim> list = new ArrayList<>();
                for (String line : lines(assets, "shims/index.txt")) {
                    if (line.startsWith("#")) continue;
                    String[] p = line.trim().split("\\s+");
                    if (p.length != 3) continue;
                    Shim s = new Shim();
                    s.host = p[0];
                    s.path = p[1];
                    s.script = bytes(assets, "shims/" + p[2]);
                    list.add(s);
                }
                shims = list;
                genericBoxes = new HashSet<>(lines(assets, "cosmetic_generic.txt"));
                String[] boxes = lines(assets, "cosmetic_sites.txt").toArray(new String[0]);
                Arrays.sort(boxes);
                siteBoxes = boxes;
            } catch (IOException e) {
                // A missing list only means less is blocked.
            }
        }, "adblock-loader").start();
    }

    /** Should this request from a page be blocked? (Never called for the page itself.) */
    boolean isBlocked(String host, String pageHost) {
        return Hosts.listed(domains, host)
                || (pageHost != null && !Hosts.sameSite(host, pageHost) && Hosts.listed(thirdParty, host));
    }

    /** Is this a place only ads would send you to? */
    boolean isAdPage(String host) {
        return Hosts.listed(domains, host) || Hosts.listed(popups, host) || Hosts.listed(thirdParty, host);
    }

    /** A harmless stand-in for an ad script that video players wait for, or null. */
    byte[] standIn(String host, String path) {
        List<Shim> list = shims;
        if (list == null || host == null || path == null) return null;
        for (Shim s : list) {
            if ((host.equals(s.host) || host.endsWith("." + s.host)) && path.contains(s.path)) return s.script;
        }
        return null;
    }

    /** CSS selectors of ad boxes on this particular site. */
    List<String> boxesForSite(String host) {
        List<String> out = new ArrayList<>();
        String[] all = siteBoxes;
        if (all == null || host == null) return out;
        Set<String> keep = new HashSet<>();
        for (String h = host; h.indexOf('.') > 0; h = h.substring(h.indexOf('.') + 1)) {
            String prefix = h + "\t";
            int i = Arrays.binarySearch(all, prefix);
            for (i = i < 0 ? -i - 1 : i; i < all.length && all[i].startsWith(prefix); i++) {
                String selector = all[i].substring(prefix.length());
                if (selector.startsWith("!")) keep.add(selector.substring(1));
                else out.add(selector);
            }
        }
        out.removeAll(keep);
        return out;
    }

    /** Of the names used on a page, those known to be ad boxes. */
    List<String> adBoxes(List<String> names) {
        List<String> out = new ArrayList<>();
        Set<String> known = genericBoxes;
        if (known != null) for (String n : names) if (known.contains(n)) out.add(n);
        return out;
    }

    private static long[] hashes(AssetManager assets, String file) throws IOException {
        long[] out = new long[1 << 16];
        int n = 0;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(assets.open(file), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isEmpty()) continue;
                if (n == out.length) out = Arrays.copyOf(out, n * 2);
                out[n++] = Hosts.hash(line, 0);
            }
        }
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    static List<String> lines(AssetManager assets, String file) throws IOException {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(assets.open(file), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) if (!line.isEmpty()) out.add(line);
        }
        return out;
    }

    static byte[] bytes(AssetManager assets, String file) throws IOException {
        try (InputStream in = assets.open(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
}
