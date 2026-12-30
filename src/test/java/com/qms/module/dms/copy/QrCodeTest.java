package com.qms.module.dms.copy;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.assertj.core.api.Assertions.*;

/** With -Dqr.out=folder the codes are written as pictures, to read them back with a real scanner. */
class QrCodeTest {

    @Test
    void everyVersionHasTheRightSize() throws Exception {
        int[] most = {14, 26, 42, 62, 84, 106, 122, 152, 180, 213};   // bytes at level M, ISO/IEC 18004 table 7
        for (int v = 1; v <= 10; v++) {
            String text = "x".repeat(most[v - 1]);
            boolean[][] code = QrCode.of(text);
            assertThat(code).hasDimensions(17 + 4 * v, 17 + 4 * v);
            String out = System.getProperty("qr.out");
            if (out != null) {
                write(QrCode.of("http://localhost/check?c=" + "a1".repeat(100).substring(0, Math.max(0, most[v - 1] - 25))), new File(out, "v" + v + ".png"));
            }
        }
    }

    @Test
    void tooLongATextIsRefused() {
        assertThatThrownBy(() -> QrCode.of("x".repeat(214))).isInstanceOf(IllegalArgumentException.class);
    }

    private static void write(boolean[][] code, File to) throws Exception {
        int n = code.length + 8, k = 8;
        BufferedImage img = new BufferedImage(n * k, n * k, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < n * k; y++) for (int x = 0; x < n * k; x++) {
            int r = y / k - 4, c = x / k - 4;
            img.setRGB(x, y, r >= 0 && c >= 0 && r < code.length && c < code.length && code[r][c] ? 0 : 0xFFFFFF);
        }
        ImageIO.write(img, "png", to);
    }
}
