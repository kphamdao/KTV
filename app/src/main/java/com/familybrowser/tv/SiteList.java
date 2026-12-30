package com.familybrowser.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The usual websites (CrackStreams, FlixTor, kisskh, PPV), in one small list kept on GitHub, so a site
 * that moves to a new address is followed without a new app: the file at ktv.sitesUrl (gradle.properties; public, so
 * the TV signs in to nothing). The build also bundles the list (ktv.sitesFile) as the app's own copy (for its first
 * start, and whenever GitHub can't be reached).
 *
 * <pre>
 * {"version": 1, "sites": [{"id": "flixtor", "name": "FlixTor", "address": "https://flixtor.to",
 *                            "also": ["https://flixtor.id"], "section": "Movies & TV shows"}, ...]}
 * </pre>
 *
 * id never changes; address is where the site is now; also its other addresses, tried in turn when the main one
 * doesn't open; section: the heading it stands under on My Websites (none: with the viewer's own). A site added to the list appears on My Websites by itself (unless hidden there), and one taken off the
 * list leaves it. A list that doesn't read right is ignored. No Android code here, so it can be tested on a computer.
 */
final class SiteList {
    static final String SOURCE = BuildConfig.SITES_URL;

    /** One of the usual sites. */
    static final class Usual {
        final String id, name, address, section;
        final List<String> also;

        Usual(String id, String name, String address, List<String> also, String section) {
            this.id = id;
            this.name = name;
            this.address = address;
            this.also = also;
            this.section = section;
        }

        /** Its address, then its other ones. */
        List<String> addresses() {
            List<String> out = new ArrayList<>();
            out.add(address);
            out.addAll(also);
            return out;
        }

        /** Is this host (any part of it: www., v2.) one of its addresses? */
        boolean at(String host) {
            for (String a : addresses()) if (Hosts.sameSite(host(a), host)) return true;
            return false;
        }
    }

    /** A usual site's tile whose address isn't on the list any more, and where the list says it is now. */
    static final class Move {
        final Site tile;
        final String to;

        Move(Site tile, String to) {
            this.tile = tile;
            this.to = to;
        }
    }

    private List<Usual> current;
    private String currentText;

    /** The app's own copy, and the newest one read from GitHub before (null if none). */
    SiteList(String builtInText, String savedText) {
        List<Usual> saved = parse(savedText), builtIn = parse(builtInText);
        current = saved != null ? saved : builtIn != null ? builtIn : Collections.emptyList();
        currentText = saved != null ? savedText : builtInText;
    }

    List<Usual> current() {
        return current;
    }

    /** Takes a list read from GitHub: false when it doesn't read right or is what the TV has already. */
    boolean use(String text) {
        List<Usual> list = parse(text);
        if (list == null || text.equals(currentText)) return false;
        current = list;
        currentText = text;
        return true;
    }

    /** The sections of My Websites, in the order the list names them. */
    List<String> sections() {
        List<String> out = new ArrayList<>();
        for (Usual u : current) if (u.section != null && !out.contains(u.section)) out.add(u.section);
        return out;
    }

    Usual get(String id) {
        if (id == null) return null;
        for (Usual u : current) if (u.id.equals(id)) return u;
        return null;
    }

    /** The usual site at this host (any of its addresses), or null. */
    Usual at(String host) {
        if (host == null || host.isEmpty()) return null;
        for (Usual u : current) if (u.at(host)) return u;
        return null;
    }

    /**
     * The usual site a tile or page is of: at one of its addresses, else at an old one (the same name under another
     * ending: a tile still at crackstreams.mx is CrackStreams, now at crackstreams.sc). Or null.
     */
    Usual of(String host) {
        Usual u = at(host);
        if (u != null || host == null) return u;
        String name = Hosts.label(host);
        if (name.length() < 4) return null;
        for (Usual x : current) for (String a : x.addresses()) if (name.equals(Hosts.label(host(a)))) return x;
        return null;
    }

    /**
     * Brings the tiles up to date with the list: a tile of a usual site becomes known as it (its id; it keeps its
     * own name and address), a usual site not on My Websites (new on the list) is added, unless it was hidden, and
     * the tile of one that was taken off the list goes. Websites the viewer added stay. True when anything changed.
     */
    boolean settle(List<Site> tiles, Collection<String> hidden) {
        boolean changed = !current.isEmpty() && tiles.removeIf(t -> t.id != null && get(t.id) == null);
        for (Site t : tiles) {
            if (t.id == null) {
                Usual u = of(t.host());
                if (u != null && find(tiles, u.id) == null) {
                    t.id = u.id;
                    changed = true;
                }
            }
            // A usual site's tile named after an address ("crackstream.mx", "https://v2.streameast.ga/") takes the
            // list's name: an old address there would only confuse once the site moves. Other names stay.
            Usual u = get(t.id);
            if (u != null && addressLike(t.name) && !t.name.equals(u.name)) {
                t.name = u.name;
                changed = true;
            }
        }
        for (Usual u : current) {
            if (find(tiles, u.id) != null || hidden.contains(u.id)) continue;
            tiles.add(new Site(u.name, u.address, u.id, u.address));
            changed = true;
        }
        return changed;
    }

    /**
     * The usual sites whose tile address isn't on the list any more. Not one that went to its new address by
     * itself (the site sent it there) while the list still said what it says now: the list is behind, not the tile.
     */
    List<Move> moved(List<Site> tiles) {
        List<Move> out = new ArrayList<>();
        for (Site t : tiles) {
            Usual u = get(t.id);
            if (u == null) continue;
            boolean listed = false;
            for (String a : u.addresses()) if (sameHost(a, t.url)) listed = true;
            if (listed || (t.listed != null && sameHost(t.listed, u.address))) continue;
            out.add(new Move(t, u.address));
        }
        return out;
    }

    /** A name that is really a web address: "crackstream.mx", "flexor.To", "https://v2.streameast.ga/". */
    static boolean addressLike(String name) {
        return name != null && !name.trim().contains(" ") && name.trim().matches("(?i)(https?://)?[a-z0-9-]+(\\.[a-z0-9-]+)+(/\\S*)?");
    }

    static Site find(List<Site> tiles, String id) {
        if (id == null) return null;
        for (Site t : tiles) if (id.equals(t.id)) return t;
        return null;
    }

    /** A list that reads right: version 1, a few sites, each with its own id, a short name and web addresses. */
    static List<Usual> parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            JSONObject file = new JSONObject(text);
            if (file.optInt("version") != 1) return null;
            JSONArray sites = file.getJSONArray("sites");
            if (sites.length() < 1 || sites.length() > 40) return null;
            List<Usual> out = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < sites.length(); i++) {
                JSONObject s = sites.getJSONObject(i);
                String id = s.optString("id"), name = s.optString("name"), address = s.optString("address");
                if (id.isEmpty() || !ids.add(id) || name.isEmpty() || name.length() > 40 || !web(address)) return null;
                List<String> also = new ArrayList<>();
                JSONArray more = s.optJSONArray("also");
                for (int j = 0; more != null && j < more.length(); j++) {
                    String a = more.optString(j);
                    if (!web(a)) return null;
                    also.add(a);
                }
                String section = s.optString("section").trim();
                out.add(new Usual(id, name, address, also, section.isEmpty() || section.length() > 30 ? null : section));
            }
            return out;
        } catch (JSONException e) {
            return null;
        }
    }

    /** An http(s) address with a host. */
    static boolean web(String address) {
        return address != null && address.toLowerCase(Locale.ROOT).matches("https?://.+") && host(address) != null;
    }

    /** The host of an address (lowercase), or null. */
    static String host(String address) {
        try {
            String h = new URI(address).getHost();
            return h == null ? null : h.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    /** The same host (but for www. or m.) and port. */
    static boolean sameHost(String a, String b) {
        try {
            URI x = new URI(a), y = new URI(b);
            if (x.getHost() == null || y.getHost() == null) return a.equals(b);
            return Hosts.plain(x.getHost()).equals(Hosts.plain(y.getHost())) && x.getPort() == y.getPort();
        } catch (Exception e) {
            return a != null && a.equals(b);
        }
    }

    /**
     * A tile's address at a new place: the new scheme and host, its own page and query kept. A tile at a site's
     * front page takes the whole new address when {@code whole} (a list's address can have a page: "v2.x.ga/").
     */
    static String moveTo(String tileUrl, String to, boolean whole) {
        try {
            URI old = new URI(tileUrl), fresh = new URI(to);
            String path = old.getRawPath(), query = old.getRawQuery(), part = old.getRawFragment();
            boolean front = (path == null || path.isEmpty() || path.equals("/")) && query == null;
            if ((whole && front) || fresh.getScheme() == null || fresh.getRawAuthority() == null) return to;
            StringBuilder b = new StringBuilder(fresh.getScheme()).append("://").append(fresh.getRawAuthority());
            b.append(path == null || path.isEmpty() ? "/" : path);
            if (query != null) b.append('?').append(query);
            if (part != null) b.append('#').append(part);
            return b.toString();
        } catch (Exception e) {
            return to;
        }
    }

    /** Reads the list on GitHub (call it off the main thread): its text, or null. */
    static String download() {
        return Net.text(SOURCE, 65536);
    }
}
