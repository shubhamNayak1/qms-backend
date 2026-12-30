package com.qms.module.qms.common.export;

import com.lowagie.text.Chunk;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.Phrase;
import com.qms.module.dms.service.InlineImages;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Puts the pictures of a rich text into the printed record, at the place they have in the text. */
@Slf4j
@Component
@RequiredArgsConstructor
class ReportPictures {

    private static final Pattern IMG = Pattern.compile("(?i)<img\\b[^>]*?\\bsrc\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>");
    private static final Pattern MARK = Pattern.compile("\\[\\[picture:([^\\]\\s]+)]]");
    private static final String MISSING = "[Picture: see the record in the QMS]";

    // The report helpers are static, so the way to the storage is, too.
    private static volatile Function<String, byte[]> source = key -> null;

    private final InlineImages images;

    @PostConstruct
    void connect() { source = key -> images.read(key).bytes(); }

    /** Pictures survive as marks when the tags are taken out of the text. */
    static String mark(String html) { return IMG.matcher(html).replaceAll(" [[picture:$1]] "); }

    /** Text with its pictures, none wider than {@code width}. */
    static void add(Phrase to, String text, Font font, float width) {
        Matcher m = MARK.matcher(text);
        int at = 0;
        while (m.find()) {
            to.add(new Chunk(text.substring(at, m.start()), font));
            Image picture = picture(m.group(1), width);
            if (picture == null) to.add(new Chunk(MISSING, font));
            else {
                to.add(new Chunk("\n", font));
                to.add(new Chunk(picture, 0, 0, true));
                to.add(new Chunk("\n", font));
            }
            at = m.end();
        }
        to.add(new Chunk(text.substring(at), font));
    }

    private static Image picture(String src, float width) {
        try {
            byte[] bytes = src.startsWith(InlineImages.PATH) ? source.apply(src.substring(InlineImages.PATH.length()))
                    : src.startsWith("data:image/") ? Base64.getDecoder().decode(src.substring(src.indexOf(',') + 1)) : null;
            if (bytes == null) return null;
            Image image = Image.getInstance(bytes);
            if (image.getWidth() > width || image.getHeight() > 260) image.scaleToFit(width, 260);
            return image;
        } catch (Exception ex) {
            log.warn("Picture left out of a report: {}", ex.toString());
            return null;
        }
    }
}
