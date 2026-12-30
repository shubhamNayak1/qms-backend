package com.qms.module.dms.service;

import com.lowagie.text.pdf.PdfReader;
import com.qms.module.dms.copy.DmsSettings.*;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** The stamp picture follows position, size and strength; the company logo does not. */
class StampPictureTest {

    private final DmsCopyWatermarkService stamps = new DmsCopyWatermarkService();

    @Test
    void positionAndSizeChangeTheStampPicture() throws Exception {
        double[] small = picture(StampPosition.DIAGONAL, StampSize.SMALL), large = picture(StampPosition.DIAGONAL, StampSize.LARGE);
        double[] smallTop = picture(StampPosition.TOP, StampSize.SMALL), largeTop = picture(StampPosition.TOP, StampSize.LARGE);
        assertThat(large[0]).isGreaterThan(small[0] * 2);
        assertThat(largeTop[0]).isGreaterThan(smallTop[0] * 1.9);
        assertThat(large[1]).as("turned").isNotZero();
        assertThat(largeTop[1]).as("upright").isZero();
        assertThat(large[2]).as("in the middle of the page").isBetween(300.0, 600.0);
        assertThat(largeTop[2]).as("at the top, but on the page").isBetween(800.0, 842.0 - largeTop[3]);
    }

    /** Length of the picture's lower edge, its slope, the height of its lower left corner and its own height. */
    private double[] picture(StampPosition position, StampSize size) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "png", png);
        String data = "data:image/png;base64," + Base64.getEncoder().encodeToString(png.toByteArray());
        Style style = new Style(position, size, 20, data, data, LogoPosition.LEFT, 26, new Watermark(WatermarkType.NONE, null, 18, 45, null));
        byte[] pdf = stamps.stamp(stamps.samplePages(), new DmsCopyWatermarkService.Mark("UNCONTROLLED COPY", Color.GRAY, List.of("line"), null, Map.of()), style);
        String page = new String(new PdfReader(pdf).getPageContent(1), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("([-\\d.]+) ([-\\d.]+) ([-\\d.]+) ([-\\d.]+) ([-\\d.]+) ([-\\d.]+) cm\\s*/\\w+ Do").matcher(page);
        assertThat(m.find()).isTrue();
        double a = Double.parseDouble(m.group(1)), b = Double.parseDouble(m.group(2)), d = Double.parseDouble(m.group(4)), f = Double.parseDouble(m.group(6));
        int strength = page.lastIndexOf(" gs", m.start()), before = page.lastIndexOf(" gs", strength - 1);
        assertThat(before).as("the picture is drawn with the first strength, the one of the stamp").isNegative();
        assertThat(m.find()).isTrue();
        assertThat(m.group(6)).as("the company logo stays where it is").isEqualTo("808");
        assertThat(m.group(1)).isEqualTo("26");
        assertThat(m.find()).isFalse();
        return new double[]{Math.hypot(a, b), b, f, d};
    }
}
