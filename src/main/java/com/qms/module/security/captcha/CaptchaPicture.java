package com.qms.module.security.captcha;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Random;

/**
 * Draws the characters of a sign-in picture as lines, so the server needs no
 * fonts installed. Only characters that are not easily mistaken for another.
 */
final class CaptchaPicture {

    /** Lines through points on a grid 4 wide and 6 high; a space lifts the pen. */
    private static final Map<Character, String> SHAPES = Map.ofEntries(
            Map.entry('A', "06,20,46 14,34"),
            Map.entry('C', "41,30,10,01,05,16,36,45"),
            Map.entry('E', "40,00,06,46 03,33"),
            Map.entry('F', "40,00,06 03,33"),
            Map.entry('H', "00,06 40,46 03,43"),
            Map.entry('J', "10,40,45,36,16,05"),
            Map.entry('K', "00,06 40,03,46"),
            Map.entry('L', "00,06,46"),
            Map.entry('M', "06,00,23,40,46"),
            Map.entry('N', "06,00,46,40"),
            Map.entry('P', "06,00,30,41,42,33,03"),
            Map.entry('R', "06,00,30,41,42,33,03 23,46"),
            Map.entry('T', "00,40 20,26"),
            Map.entry('U', "00,05,16,36,45,40"),
            Map.entry('W', "00,16,23,36,40"),
            Map.entry('X', "00,46 40,06"),
            Map.entry('Y', "00,23,40 23,26"),
            Map.entry('3', "01,10,30,41,42,33,23 33,44,45,36,16,05"),
            Map.entry('4', "36,30,04,44"),
            Map.entry('7', "00,40,16"));

    static final String LETTERS = "ACEFHJKLMNPRTUWXY347";

    private static final int W = 240, H = 80;

    private CaptchaPicture() {}

    static byte[] png(String text, Random random) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(0xF3F6FA));
            g.fillRect(0, 0, W, H);
            for (int i = 0; i < 6; i++) {
                g.setColor(new Color(0x9FB3C8));
                g.setStroke(new BasicStroke(1.5f));
                g.draw(new CubicCurve2D.Double(0, random.nextInt(H), W / 3.0, random.nextInt(H),
                        2 * W / 3.0, random.nextInt(H), W, random.nextInt(H)));
            }
            double step = (W - 30.0) / text.length();
            for (int i = 0; i < text.length(); i++) {
                AffineTransform at = AffineTransform.getTranslateInstance(15 + step * (i + 0.5), H / 2.0 + random.nextInt(9) - 4);
                at.rotate(Math.toRadians(random.nextInt(37) - 18));
                at.shear((random.nextInt(31) - 15) / 100.0, 0);
                double size = 6.2 + random.nextInt(13) / 10.0;
                at.scale(size, size);
                at.translate(-2, -3);
                g.setColor(new Color(20 + random.nextInt(50), 40 + random.nextInt(50), 90 + random.nextInt(60)));
                g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(at.createTransformedShape(shape(text.charAt(i))));
            }
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path2D shape(char c) {
        Path2D path = new Path2D.Double();
        for (String line : SHAPES.get(c).split(" ")) {
            boolean first = true;
            for (String p : line.split(",")) {
                int x = p.charAt(0) - '0', y = p.charAt(1) - '0';
                if (first) path.moveTo(x, y); else path.lineTo(x, y);
                first = false;
            }
        }
        return path;
    }
}
