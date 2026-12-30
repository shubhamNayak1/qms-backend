package com.qms.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlSanitizerTest {

    @Test
    void picturesKeepTheirAddress() {
        String own = "<p>See <img src=\"/api/v1/dms/inline-images/2026/12/inline-2026-12-30/a-b.png\"></p>";
        assertThat(HtmlSanitizer.sanitize(own)).isEqualTo(own);
        assertThat(HtmlSanitizer.sanitize("<img src=\"data:image/png;base64,AAAA\">")).contains("data:image/png;base64,AAAA");
        assertThat(HtmlSanitizer.isEffectivelyEmpty(own)).isFalse();
        assertThat(HtmlSanitizer.isEffectivelyEmpty("<p><br></p>")).isTrue();
    }

    @Test
    void whatTheBrowserAddsAndScriptsAreTakenOut() {
        assertThat(HtmlSanitizer.sanitize("<img src=\"/api/x.png\" srcset=\"blob:http://localhost/1\" onerror=\"alert(1)\">")).isEqualTo("<img src=\"/api/x.png\">");
        assertThat(HtmlSanitizer.sanitize("<a href=\"javascript:alert(1)\">x</a><img src=\"javascript:alert(1)\"><script>1</script>")).doesNotContain("javascript", "script");
        assertThat(HtmlSanitizer.sanitize("<a href=\"data:text/html,x\">x</a>")).doesNotContain("data:");
    }
}
