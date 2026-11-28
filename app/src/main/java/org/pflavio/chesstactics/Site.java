package org.pflavio.chesstactics;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.regex.*;

/** Understands the public book's contents, position links, and original figure markup. */
final class Site {
    static final String HOME = "https://www.chesstactics.org/";
    static final Pattern POSITION = Pattern.compile("/(?:[A-Za-z0-9_~.,%+()'-]+/)*([0-9]+)_([0-9]+)_([0-9]+)_([0-9]+)\\.html");
    static final Pattern COUNT = Pattern.compile("(\\d+)\\s+of\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    static final Pattern LINK = Pattern.compile("(?i)https?://(?:www\\.)?chesstactics\\.org/[^\\s<>\"]+");
    static final Safelist MARKUP = new Safelist().addTags("p","i","em","b","strong","u","a","br",
        "small","ol","ul","li","sup","sub","blockquote","h1","h2","h3","h4","table","tr","td","th","tbody","img","div","span")
        .addAttributes("a","href").addProtocols("a","href","https","http")
        .addAttributes("img","src","alt").addProtocols("img","src","https");

    static String path(String url) {
        try {
            URI u = new URI(url);
            if (!("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))
                    || u.getPort() != -1 || u.getRawUserInfo() != null
                    || !("chesstactics.org".equalsIgnoreCase(u.getHost()) || "www.chesstactics.org".equalsIgnoreCase(u.getHost()))) return "";
            return u.getRawPath();
        } catch (Exception e) { return ""; }
    }
    static String lesson(String url) {
        String p = path(url);
        return POSITION.matcher(p).matches() ? HOME.substring(0, HOME.length()-1) + p : "";
    }
    static String fromShared(String value) {
        Matcher m = LINK.matcher(value);
        while (m.find()) {
            String s = m.group().replaceFirst("(?i)(\\.html)(?:[).,;!]+)$", "$1");
            String link = lesson(s);
            if (!link.isEmpty()) return link;
        }
        return "";
    }
    static String id(String url) {
        Matcher m = POSITION.matcher(path(url));
        return m.matches() ? m.group(1)+"."+m.group(2)+"."+m.group(3)+"."+m.group(4) : "";
    }
    static String topic(String url) {
        String id = id(url);
        return id.isEmpty() ? "" : id.substring(0, id.lastIndexOf('.'));
    }
    static class Topic {
        final String part, chapter, title, url;
        Topic(String p, String c, String t, String u) { part=p; chapter=c; title=t; url=u; }
    }
    static class Page {
        String html;
        final String url, title, trail, text, previous, next, caption;
        final List<String> images;
        final int number, total;
        Page(String url, String title, String trail, String html, String text, String prev, String next,
             String caption, List<String> images, int number, int total) {
            this.url=url; this.title=title; this.trail=trail; this.html=html; this.text=text;
            previous=prev; this.next=next; this.caption=caption; this.images=images;
            this.number=number; this.total=total;
        }
    }
    static String nav(Document doc, String selector) {
        Element a = doc.selectFirst(".navigation a."+selector);
        return a == null ? "" : lesson(a.absUrl("href"));
    }
    static String image(String url) throws IOException {
        String p = path(url);
        if (p == null || !p.matches("/(?:gfx|img)/[A-Za-z0-9_.,%+()' /-]+(?i:\\.(?:svg|png|gif|jpe?g|webp))")
                || p.contains("..")) throw new IOException("Unrecognized diagram address.");
        return HOME.substring(0,HOME.length()-1) + p;
    }
    static Page parse(String url, String html) throws IOException {
        Document doc = Jsoup.parse(html, url);
        Element prose = doc.selectFirst(".tactics.text");
        Element nav = doc.selectFirst(".navigation > span");
        if (prose == null || nav == null) throw new IOException("The source lesson layout changed.");
        Matcher count = COUNT.matcher(nav.text());
        if (!count.find()) throw new IOException("Missing position count.");
        int number = Integer.parseInt(count.group(1)), total = Integer.parseInt(count.group(2));
        if (number < 1 || number > total || total > 1000) throw new IOException("Invalid position count.");
        Element crumbs = doc.selectFirst("ol.breadcrumb");
        List<String> names = crumbs == null ? new ArrayList<>() : crumbs.select("a").eachText();
        Element heading = prose.selectFirst("h3");
        String title = heading != null ? heading.text() : names.isEmpty() ? id(url) : names.get(names.size()-1);
        String trail = String.join("  /  ", names.subList(0,Math.max(0,names.size()-1)));
        prose.select(".header,.padding,script,style,iframe,noscript").remove();
        if (prose.text().isEmpty() && prose.select("img").isEmpty()) throw new IOException("No lesson text found.");
        Element article = new Element("article");
        Set<String> images = new LinkedHashSet<>();
        String caption = "";
        Element figure = doc.selectFirst(".tactics.figure");
        if (figure != null) {
            for (Element img : figure.select("img[src]")) {
                String original = image(img.absUrl("src"));
                if (images.add(original)) article.appendElement("img").attr("src", original).attr("alt","Original chess diagram");
            }
            caption = figure.select(".figure-label,.to-move").text();
            if (!caption.isEmpty()) article.appendElement("p").appendElement("small").text(caption);
        }
        for (Element img : prose.select("img[src]")) {
            String original = image(img.absUrl("src"));
            images.add(original);
            img.attr("src",original);
        }
        for (Element a : prose.select("a[href]")) a.attr("href",a.absUrl("href"));
        article.appendChild(prose);
        String safe = Jsoup.clean(article.html(),url,MARKUP,new Document.OutputSettings().prettyPrint(false));
        return new Page(url,title,trail,safe,article.text(),nav(doc,"previous"),nav(doc,"next"),
            caption,new ArrayList<>(images),number,total);
    }
}
