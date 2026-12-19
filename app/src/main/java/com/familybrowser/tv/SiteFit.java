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
    /** Addresses blocked on this site's pages (any frame): its chat box, ad loaders no list knows yet. */
    final List<String> blocked;
    /** CSS for its pages: parts hidden, sizes. */
    private final List<String> rules;
    /**
     * Run on its pages as they show (and again when they finish): the site's own helps. May answer a word for the
     * app: "members" (StreamEast: this game is only for paying members).
     */
    final String script;

    /**
     * Only live games here: every video is live, even when it says it's a 20-second clip (CrackStreams' streams come
     * in short pieces; the bar showed "0:00 / 0:20" and a time it would end).
     */
    boolean live() {
        return id.equals("crackstreams") || id.equals("streameast") || id.equals("ppv");
    }

    private SiteFit(String id, List<String> blocked, List<String> rules, String script) {
        this.id = id;
        this.blocked = blocked;
        this.rules = rules;
        this.script = script;
    }

    private static final SiteFit NONE = new SiteFit("", Collections.emptyList(), Collections.emptyList(), null);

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
     * the stream buttons and the whole player on the screen, the page brought to it.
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
                    // a game: the player fits under its stream buttons
                    ".player-container #videoPlayer,.player-container #videoPlayer iframe{height:calc(100vh - 64px)!important;"
                            + "min-height:0!important}"),
            // A game page: bring the stream buttons and the player up to the top of the screen, once.
            "(function(){var p=document.querySelector('.player-container');"
                    + "if(p&&!window.fbFitPlayer){window.fbFitPlayer=1;p.scrollIntoView({block:'start'});}return '';})()");

    /**
     * StreamEast: games, each with a list of sources. Its pages led with "Go Premium" adverts (the home, a game), a
     * newsletter bubble, a chat; its pop-up ads come from an address no list knows. Since its Premium (seen
     * 2026-12-15), many games are members-only: every source of a game locked, the player saying "This live feed is
     * for members". Now: the adverts gone, a free source chosen when the one shown is locked, and when none is free
     * the app says so in plain words (instead of leaving the viewer at "Get Premium").
     */
    private static final SiteFit STREAMEAST = new SiteFit("streameast",
            Arrays.asList(
                    "daffytrainel.com"),      // its pop-up ad loader (Adcash) on every page, 2026-12-15; on no list
            Arrays.asList(
                    hide("#discount-topbar", "#se-back-to-top", ".discount-feed-banner", ".se-board__promo", "#nl-corner", "#nl-fab",
                            "#nl-hub-fab", "#nl-hub-panel", "#nl-popup", "#live-chat-iframe", ".se-stream-mob__chat",
                            ".se-stream-mob__share", ".se-player-share", "footer.se-site-footer", ".se-chrome__cta",
                            ".se-mob-auth-login", ".se-mob-auth-register", ".se-mob-auth-btn", ".se-mob-premium-cta",
                            // a members-only game's "Get Premium" and "Create a free account first" (the arrows went
                            // to nothing else there), and every other way to its sign-up and payment pages
                            "a[href*=\"/buy-premium\"]", "a[href*=\"auth.streamea.st\"]"),
                    // The little favourite stars inside each game's card: Down from a card landed on one, and OK
                    // there marks a favourite instead of opening the game. Kept in place (the card's look), out of reach.
                    ".m-card__fav{visibility:hidden!important;pointer-events:none!important}"),
            // A game showing a locked source: go to its first free source; none free: tell the app (once a page).
            // (Its sources are in two lists: .stream-alt-item, "-pro" when locked, and the sheet's
            // .se-stream-mob-sheet__link, "is-pro" when locked.)
            "(function(){var items=document.querySelectorAll('.stream-alt-item,.se-stream-mob-sheet__link');"
                    + "var on=document.querySelector('.stream-alt-item.active,.se-stream-mob-sheet__link.is-active');"
                    + "function pro(e){return /stream-alt-item-pro|is-pro/.test(e.className);}"
                    + "var locked=on?pro(on):!!document.querySelector('#se-player-root[data-state=gate]');"
                    + "if(!locked)return '';var free=null;for(var i=0;i<items.length;i++)"
                    + "if(!pro(items[i])&&items[i].href){free=items[i];break;}"
                    + "if(free&&free.href&&free.href!==location.href){location.href=free.href;return '';}"
                    + "if(window.fbFitTold)return '';window.fbFitTold=1;return 'members';})()");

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
                            "mat-toolbar-row button[routerlink=\"/FAQ\"]", "mat-toolbar-row app-theme",
                            "mat-toolbar-row app-account"),
                    "video::cue{font-size:130%;background:rgba(0,0,0,.72);color:#fff;line-height:1.25}"),
            // "Request Drama" has nothing to tell it by but its words. And an episode opened straight from its address
            // (as Continue watching does) is only called "kisskh | Asian Dramas & Movies": named from the page (the
            // show's name on it, the episode's number in the address) once the page has drawn it.
            "(function(){var b=document.querySelectorAll('mat-toolbar-row button');for(var i=0;i<b.length;i++)"
                    + "if(/Request Drama/.test(b[i].innerText||''))b[i].style.setProperty('display','none','important');"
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
            Collections.emptyList(),
            // its round "back to the top" button sat over the right-hand posters (Back does that in the app)
            Collections.singletonList(hide("footer.footer", ".back-to-top")),
            null);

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
                    "main:has(> div.fixed.inset-x-0.bottom-0){padding-bottom:0!important}"),
            null);

    /** The fit for a usual site's id ("" or unknown: nothing extra). */
    static SiteFit of(String id) {
        if (id == null) return NONE;
        switch (id) {
            case "crackstreams": return CRACKSTREAMS;
            case "streameast": return STREAMEAST;
            case "kisskh": return KISSKH;
            case "flixtor": return FLIXTOR;
            case "ppv": return PPV;
            default: return NONE;
        }
    }

    boolean blocks(String host) {
        if (host == null) return false;
        for (String b : blocked) if (host.equals(b) || host.endsWith("." + b)) return true;
        return false;
    }

    /** The CSS for its pages. */
    String css() {
        return String.join("\n", new ArrayList<>(rules));
    }
}
