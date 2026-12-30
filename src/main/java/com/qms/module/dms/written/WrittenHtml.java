package com.qms.module.dms.written;

import com.lowagie.text.Image;
import com.qms.common.exception.AppException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.safety.Safelist;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** What the editor may send, and the plain text of it. */
final class WrittenHtml {

    // Pictures are part of the text itself, so that a version always keeps the pictures it was approved with.
    private static final Safelist ALLOWED = new Safelist()
            .addTags("p", "br", "strong", "b", "em", "i", "u", "s", "sub", "sup", "ol", "ul", "li", "h1", "h2", "h3",
                    "blockquote", "pre", "div", "span", "a", "img", "table", "tbody", "thead", "tr", "td", "th")
            .addAttributes("p", "class", "style").addAttributes("span", "class", "style").addAttributes("div", "class")
            .addAttributes("h1", "class").addAttributes("h2", "class").addAttributes("h3", "class").addAttributes("blockquote", "class")
            .addAttributes("li", "class", "data-list").addAttributes("td", "class", "data-row").addAttributes("strong", "style").addAttributes("em", "style")
            .addAttributes("a", "href", "target").addProtocols("a", "href", "http", "https", "mailto").addEnforcedAttribute("a", "rel", "noopener noreferrer")
            .addAttributes("img", "src", "width", "alt").addProtocols("img", "src", "data");
    private static final Document.OutputSettings AS_IS = new Document.OutputSettings().prettyPrint(false);

    private WrittenHtml() {}

    static String clean(String html) {
        if (html == null || html.isBlank()) return "";
        String clean = Jsoup.clean(html, "", ALLOWED, AS_IS);
        Element body = body(clean);
        for (Element img : body.select("img")) picture(img);
        return body.text().isBlank() && body.select("img").isEmpty() ? "" : clean;
    }

    static Element body(String html) { return Jsoup.parseBodyFragment(html == null ? "" : html).body(); }

    static Image picture(Element img) {
        String src = img.attr("src");
        if (!src.startsWith("data:image/png;base64,") && !src.startsWith("data:image/jpeg;base64,")) throw AppException.badRequest("Pictures must be PNG or JPG. Add them with the picture button.");
        try { return Image.getInstance(Base64.getDecoder().decode(src.substring(src.indexOf(',') + 1))); }
        catch (Exception ex) { throw AppException.badRequest("One of the pictures can't be read. Remove it and add it again as PNG or JPG."); }
    }

    /** One line per paragraph, list entry or table row, for the search and for comparing versions. */
    static String plain(List<Section> sections) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < sections.size(); i++) {
            out.append(i + 1).append(". ").append(sections.get(i).title()).append('\n');
            lines(body(sections.get(i).html()), out);
        }
        return out.toString().replaceAll("[ \\t\\u00a0]+", " ").replaceAll(" ?\\n ?", "\n").replaceAll("\n{2,}", "\n").trim();
    }

    private static void lines(Element e, StringBuilder out) {
        for (Node n : e.childNodes()) {
            if (n instanceof TextNode t) out.append(t.getWholeText().replace('\n', ' '));
            else if (n instanceof Element c) {
                switch (c.normalName()) {
                    case "br" -> out.append('\n');
                    case "img" -> out.append("[picture]");
                    case "tr" -> {
                        List<String> cells = new ArrayList<>();
                        for (Element cell : c.children()) cells.add(cell.text());
                        out.append(String.join(" | ", cells)).append('\n');
                    }
                    case "span", "strong", "b", "em", "i", "u", "s", "sub", "sup", "a" -> lines(c, out);
                    default -> {
                        if (c.normalName().equals("li")) out.append("- ");
                        lines(c, out);
                        out.append('\n');
                    }
                }
            }
        }
    }
}
