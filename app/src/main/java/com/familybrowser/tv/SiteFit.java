package com.familybrowser.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Made-to-measure for the usual websites. Every website gets the general way (arrows jump
 * between links, ads blocked by the public lists, the guard); the usual ones also get what
 * was found on each of them on the TV (2026-12-15): their own ad and chat addresses blocked, clutter hidden (so what
 * matters is at the top, and the arrows don't stop on it), and small helps of their own. Known by the usual sites'
 * list id, so it follows a site to its new address (CrackStreams moves every few weeks). If a site changes its pages,
 * a rule simply stops matching: nothing breaks. Old-style JavaScript, like the shared scripts.
 */
final class SiteFit {
    final String id;
    /**
     * Addresses blocked on this site's pages (any frame): its chat box, ad loaders no list knows yet. One that begins with
     * "/" is a folder of the site's own: decorations (see {@link #decoration}).
     */
    final List<String> blocked;
    /** CSS for its pages: parts hidden, sizes. */
    private final List<String> rules;
    /**
     * Run on its pages as they show (and again when they finish): the site's own helps.
     */
    final String script;

    /**
     * Only live games here: every video is live, even when it says it's a 20-second clip (CrackStreams' streams come
     * in short pieces; the bar showed "0:00 / 0:20" and a time it would end).
     */
    boolean live() {
        return id.equals("crackstreams") || id.equals("ppv") || id.equals("buffstreams");
    }

    /** Where to begin on its pages, when that isn't their first game or poster (a selector), or null. */
    final String start;

    private SiteFit(String id, List<String> blocked, List<String> rules, String start, String script) {
        this.start = start;
        this.id = id;
        this.blocked = blocked;
        this.rules = rules;
        this.script = script;
    }

    private static final SiteFit NONE = new SiteFit("", Collections.emptyList(), Collections.emptyList(), null, null);

    /** One rule each, so a selector this TV's browser doesn't know can't cancel the others. */
    private static String hide(String... selectors) {
        StringBuilder b = new StringBuilder();
        for (String x : selectors) b.append(b.length() > 0 ? "\n" : "").append(x).append("{display:none!important}");
        return b.toString();
    }

    /**
     * CrackStreams: home -> a sport -> a game -> its player. Its home led with a welcome, an old notice about its
     * moves and "join our Telegram", the sports cards below the screen's edge; under every page a long article for
     * search engines and a footer of links to its own home; a game page put the player's play button below the edge
     * of the TV, with a live chat beside it. Now: the sports cards first, no articles or footers, and on a game page
     * the stream buttons and the whole player on the screen, the page brought to it. The same for the two sites it
     * sends its viewers to (see {@link #linked}): NFL99 (its college football), whose chat lay over the player's foot.
     */
    private static final SiteFit CRACKSTREAMS = new SiteFit("crackstreams",
            Arrays.asList(
                    "chatango.com",           // the live chat beside the player on every game page
                    "sharethis.com",          // "share" buttons
                    "llvpn.com"),             // a second pop-up ad tag on game pages (also on EasyList)
            Arrays.asList(
                    // home: what stood above the sports cards (only where the cards lead to sports: not a sport's page)
                    hide(".main:has(> a.card[href*=\"/league/\"]) > h1", ".main:has(> a.card[href*=\"/league/\"]) > center",
                            ".main:has(> a.card[href*=\"/league/\"]) > p"),
                    hide("aside.sidebar", ".seo-box", "footer", ".sharethis-inline-share-buttons",
                            ".sharethis-inline-share-buttons + center", "#bookmarkBtn", "a[href*=\"t.me/\"]",
                            "a[href*=\"discord.\"]", "iframe[src*=\"chatango\"]", "body > br"),
                    // a sport's heading is a link to the home page, the first thing the arrows met: only a heading
                    ".main > h1 a{pointer-events:none!important;color:inherit!important;text-decoration:none!important}",
                    // a game: the player fits under its stream buttons
                    ".player-container #videoPlayer,.player-container #videoPlayer iframe{height:calc(100vh - 64px)!important;"
                            + "min-height:0!important}",
                    // NFL99: no chat column, the player as wide as the screen and whole
                    hide(".grid > aside", ".grid center:has(a[href*=\"discord.\"])"),
                    ".grid:has(> aside){display:block!important;max-width:none!important}",
                    "#linkSelector ~ #videoPlayer,#linkSelector ~ #videoPlayer iframe{height:calc(100vh - 76px)!important;"
                            + "min-height:0!important;width:100%!important}",
                    "#linkSelector{margin-bottom:12px!important;scroll-margin-top:12px}"),
            null,
            // A game page: bring the stream buttons and the player up to the top of the screen, once.
            "(function(){var p=document.querySelector('.player-container')||document.querySelector('#linkSelector');"
                    + "if(p&&!window.fbFitPlayer){window.fbFitPlayer=1;p.scrollIntoView({block:'start'});}return '';})()");

    /**
     * kisskh: Asian dramas with English subtitles. Its home led with its own "Continue watching" box, empty unless
     * signed in to kisskh ("Sign in now to save your watch history": the TV's own Continue watching does that); its
     * menu had FAQ, Request Drama, Theme (which can turn the site white) and Sign in. Now: those gone, the newest
     * episodes right under the banner, and the subtitles 30% bigger on a dark band (they are a real subtitle track,
     * drawn by the TV, also when the video fills the screen).
     */
    private static final SiteFit KISSKH = new SiteFit("kisskh",
            Collections.emptyList(),
            Arrays.asList(
                    hide("app-home > div.mt-3:has(> div.m-4)", "app-home > div.mt-4.mb-4", "app-home > div.row.px-3",
                            // that box while it still loads (its heading led to an empty page, and the page jumped
                            // when it went), and a row with nothing in it (Hollywood)
                            "app-home > div.mt-3:nth-child(2):not(:has(mat-card))",
                            "app-home > div.mt-3:not(:has(mat-card)):not(:has(mat-spinner))",
                            // the banner's dots; the app shop's picture at the foot of every page
                            "app-home button[aria-label^=\"Slide #\"]", "mat-toolbar.justify-content-around",
                            // a show: Favorite, Share, Download, Report (in the way of the episodes), a word on its
                            // adverts; on the player, the button that locks its other buttons
                            "app-drama mat-card-actions.mat-card-actions.d-flex",
                            "app-drama mat-card-content > mat-card-subtitle.mat-card-subtitle",
                            "mat-video .header .col-4 > button:not([aria-label])",
                            // Explore's round "back to the top" button, over the posters
                            ".justify-content-end.w-100 > button.mr-4.mat-icon-button",
                            ".fb-show mat-video .header",
                            "mat-toolbar-row button[routerlink=\"/FAQ\"]", "mat-toolbar-row app-theme",
                            "mat-toolbar-row app-account"),
                    "video::cue{font-size:130%;background:rgba(0,0,0,.72);color:#fff;line-height:1.25}",
                    // Icons it forgot to mark as icons: their names showed as words ("chevron_right", "home Home").
                    "mat-icon[data-mat-icon-type=font]:not(.material-icons){font-family:'Material Icons'!important;"
                            + "font-size:24px!important;line-height:1!important;font-weight:400;font-style:normal;letter-spacing:normal;text-transform:none;white-space:nowrap;"
                            + "direction:ltr;-webkit-font-feature-settings:'liga';font-feature-settings:'liga'}",
                    // A show's page (not an episode's): its picture was the whole screen, the episodes far below it. Now a
                    // strip of it, the show's name and all the episodes on the first screen, what it's about after them.
                    ".fb-show .videoplayer,.fb-show video.video{height:25vh!important;min-height:0!important;overflow:hidden}",
                    ".fb-show app-drama mat-card.mat-card{display:flex;flex-direction:column}",
                    ".fb-show app-drama mat-card-content.mat-card-content{order:9}",
                    ".fb-show video.video{object-fit:cover!important}",
                    // an episode's: the player whole under the header
                    "html:not(.fb-show) .videoplayer video.video{max-height:calc(100vh - 64px)!important}"),
            "[data-fb-start]",
            // "Request Drama" has nothing to tell it by but its words. And an episode opened straight from its address
            // (as Continue watching does) is only called "kisskh | Asian Dramas & Movies": named from the page (the
            // show's name on it, the episode's number in the address) once the page has drawn it.
            "(function(){var b=document.querySelectorAll('mat-toolbar-row button');for(var i=0;i<b.length;i++)"
                    + "if(/Request Drama/.test(b[i].innerText||''))b[i].style.setProperty('display','none','important');"
                    // A show's page: known by its address; the arrows begin at episode 1 (the list runs backwards).
                    + "function show(){var on=/^\\/Drama\\/[^\\/]+\\/?$/.test(location.pathname),r=document.documentElement;"
                    + "if(r.classList.contains('fb-show')!==on)r.classList.toggle('fb-show',on);"
                    + "var was=document.querySelector('[data-fb-start]'),e=on?document.querySelectorAll('app-drama mat-card-footer button'):[],f=null;"
                    + "for(var i=e.length-1;i>=0&&!f;i--)if(/^\\s*0*1\\b/.test(e[i].innerText||''))f=e[i];"
                    + "if(was&&was!==f)was.removeAttribute('data-fb-start');if(f&&was!==f)f.setAttribute('data-fb-start','');}"
                    + "if(!window.fbFitShow){window.fbFitShow=1;show();setInterval(show,400);}"
                    + "function name(){var m=/\\/Episode-(\\d+)/i.exec(location.pathname);if(!m)return true;"
                    + "var t=document.querySelector('mat-card-title'),n=t&&(t.innerText||'').replace(/\\s+/g,' ').trim();"
                    + "if(!n)return false;if(!new RegExp('Episode\\\\s*'+m[1]+'(\\\\D|$)','i').test(document.title))"
                    + "document.title=n+' Episode '+m[1]+' | kisskh';return true;}"
                    + "if(!name()&&!window.fbFitNaming){window.fbFitNaming=1;var k=0,w=setInterval(function(){"
                    + "if(name()||++k>30){clearInterval(w);window.fbFitNaming=0;}},500);}return '';})()");

    /**
     * FlixTor (seen signed in, 2026-12-15): the general way serves it well: the sign-in by
     * itself, a poster's OK straight to the episode playing full screen, its own subtitles already big, the Next
     * episode button. What it needed: a name per episode in Continue watching (its pages are all called "Watch all
     * Episodes of ...": see Hosts.name), and its round "back to the top" button off the posters; its footer goes.
     */
    private static final SiteFit FLIXTOR = new SiteFit("flixtor",
            // Its decorations, every season's in one folder: snow at Christmas; at New Year fireworks and bubbles drawn over the
            // whole page all the time, which kept a TV so busy that it answered the arrows late.
            Collections.singletonList("/assets/festive/"),
            // its round "back to the top" button sat over the right-hand posters (Back does that in the app); and what
            // its decorations put over the posters, should they come from somewhere else one day
            Collections.singletonList(hide("footer.footer", ".back-to-top", ".festive-flake", ".festive-spark", ".festive-phrase",
                    "canvas[class*=\"festive\"]")),
            null, null);

    /**
     * PPV (ppv.st, added 2026-12-15, with its mirrors ppv.tj, ppvs.pk... named in its own page).
     * Live games only. On the TV it shows its phone layout, with a search box pinned over the bottom of the screen
     * (it covered the lowest row of games, and the outline of one there): put at the top of the page instead, where
     * it scrolls away. Its notice about its mirror list goes, and its Christmas lights and snow, which hung over
     * every row (and kept the TV busy drawing them). A game's page: the player fits under the header, its chat goes.
     */
    private static final SiteFit PPV = new SiteFit("ppv",
            Collections.emptyList(),
            Arrays.asList(
                    // and on a game's page its chat (the arrows went from the player into its message box)
                    // and its "Share or Embed" and "Fixing playback issues" (VPN advice) buttons beside the game's
                    // name: Down from the player went to them before "Change Stream"
                    hide(".christmas-decor", "main section.isolate:has(div.bg-info\\/10)", "#chat-slot-mobile",
                            "#chat-slot-desktop", ".live-page-container button:has(.i-lucide\\:share)",
                            ".live-page-container button:has(.i-lucide\\:monitor-x)"),
                    // the player whole on the screen under the site's header (it was a screen high, its foot cut off)
                    ".live-page-container .aspect-video{max-height:calc(100vh - 64px)!important}",
                    "main > div.fixed.inset-x-0.bottom-0{position:absolute!important;top:0!important;bottom:auto!important}",
                    "main:has(> div.fixed.inset-x-0.bottom-0) > div:first-child{padding-top:82px!important}",
                    "main:has(> div.fixed.inset-x-0.bottom-0){padding-bottom:0!important}",
                    // signing in (nothing here needs it), and a foot with its API and its chat
                    hide("header a[href^=\"/auth/\"]", "footer",
                            "main section.isolate:has(a[href^=\"#\"]) > div > div:first-child:has(h2)"),
                    // the wide empty bands between its parts: what's live now was below the edge of the screen
                    "main > div section.isolate > div.flex-col{padding-top:8px!important;padding-bottom:10px!important;gap:12px!important}"),
            null, null);

    /**
     * BuffStreams (mybuffstreams.plus, added 2026-12-29): a list of today's games, then a page per game. There the
     * player was small and half below the screen, under a box with the teams and a lone "Live Streams" tab the arrows
     * stopped on. Now: the player, as big as the screen has room for, right under the site's header.
     */
    private static final SiteFit BUFFSTREAMS = new SiteFit("buffstreams",
            Collections.emptyList(),
            Arrays.asList(
                    hide(".end > div:has(.match-view-headT)", "#event-sticky-info", "footer.wrapper", "body > br"),
                    // the player's box as wide as the page, the player whole on the screen
                    "main:has(iframe#cx-iframe){max-width:none!important;margin-top:0!important}",
                    "main .row:has(iframe#cx-iframe) > [class*=col-md]{flex:0 0 100%!important;max-width:100%!important;margin-top:0!important}",
                    ".embed-responsive:has(> iframe#cx-iframe){height:calc(100vh - 146px)!important;padding:0!important}",
                    // each game is a row that opens it, with a "Watch" button of its own that does the same
                    "tr.match-card a.tv4-info{pointer-events:none!important}",
                    ".embed-responsive:has(> iframe#cx-iframe)::before{display:none!important}"),
            null, null);

    /**
     * Miruro (added 2026-12-29): anime, subbed and dubbed. Notices about its community and its addresses stood over every
     * page, with "Love the site?" and a foot; the episodes of a show were in a small box that scrolled by itself (Down
     * went astray in it). Its names of things end in letters that change with each new version of the site: only their
     * beginnings are used here. Its player: Scripts.PLAYER_IN_PAGE.
     */
    private static final SiteFit MIRURO = new SiteFit("miruro",
            Arrays.asList(
                    "theanimecommunity.com"), // the comments under every episode
            Arrays.asList(
                    hide("[class*=\"_banner_\"][role=status]", "[class*=\"_stack_\"]:has(> [class*=\"_banner_\"])", "[class*=\"_noticeSection_\"]",
                            "[class*=\"_pageWrapper_\"]:has(> footer)", "iframe[src*=\"theanimecommunity\"]",
                            // under the player: "Shortcuts" (of a keyboard), "Lights off", Download, Share
                            "[class*=\"_hideOnMobile_\"][class*=\"_playerMenuButton_\"]",
                            "[class*=\"_playerMenuButton_\"][title=\"Toggle Player Layout\"]", "[class*=\"_tagRow_\"] > [class*=\"_linkButton_\"]",
                            // the box that filters episodes by their name, and its two buttons
                            "[class*=\"_listContainer_\"]:has(> #episodes-list-container) > [class*=\"_container_\"]"),
                    // a poster's title is a link of its own to the same show: Down took two presses for each row
                    "h3[class*=\"_title_\"] a[class*=\"_cardLink_\"]{pointer-events:none!important}",
                    "#episodes-list-container{height:auto!important;max-height:none!important;overflow:visible!important}",
                    "[class*=\"_epListContainer_\"],[class*=\"_listContainer_\"]:has(> #episodes-list-container){height:auto!important;max-height:none!important;overflow:visible!important}"),
            // the front page: "Watch now" on its banner; a show's page: its player, the general way
            "[class*=\"_carouselWrapper_\"] a[href*=\"/watch/\"]", null);

    /**
     * Sites the usual ones send their viewers to for part of their games, made alike: CrackStreams' "NCAA" opens NFL99,
     * and "MethStreams" in its menu is its twin. The id of the usual site whose fit they get, or null.
     */
    static String linked(String host) {
        if (host == null) return null;
        String h = host.startsWith("www.") ? host.substring(4) : host;
        return h.equals("nfl99.com") || h.startsWith("methstreams.") ? "crackstreams" : null;
    }

    /** The fit for a usual site's id ("" or unknown: nothing extra). */
    static SiteFit of(String id) {
        if (id == null) return NONE;
        switch (id) {
            case "crackstreams": return CRACKSTREAMS;
            case "kisskh": return KISSKH;
            case "flixtor": return FLIXTOR;
            case "ppv": return PPV;
            case "buffstreams": return BUFFSTREAMS;
            case "miruro": return MIRURO;
            default: return NONE;
        }
    }

    boolean blocks(String host) {
        if (host == null) return false;
        for (String b : blocked) if (host.equals(b) || host.endsWith("." + b)) return true;
        return false;
    }

    /** Is this (the path of an address) a decoration of the site's own? Not an ad, but it keeps the TV busy drawing. */
    boolean decoration(String path) {
        if (path == null) return false;
        for (String b : blocked) if (b.startsWith("/") && path.startsWith(b)) return true;
        return false;
    }

    /** The CSS for its pages. */
    String css() {
        return String.join("\n", new ArrayList<>(rules));
    }
}
