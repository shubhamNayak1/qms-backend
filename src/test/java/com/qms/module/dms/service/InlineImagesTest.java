package com.qms.module.dms.service;

import com.qms.module.dms.service.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InlineImagesTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private final StorageService storage = mock(StorageService.class);
    private final InlineImages images = new InlineImages(storage);

    @Test
    void onlyPicturesAreStored() {
        when(storage.store(any(), startsWith("inline-"), any())).thenReturn("k");
        assertThat(images.store(new MockMultipartFile("file", "a.png", "image/png", PNG))).isEqualTo("k");
        assertThatThrownBy(() -> images.store(new MockMultipartFile("file", "a.png", "image/png", "<svg onload='x'/>".getBytes()))).hasMessageContaining("PNG, JPG or GIF");
    }

    @Test
    void nothingElseOfTheStorageIsHandedOut() {
        when(storage.retrieve(any())).thenAnswer(i -> new ByteArrayInputStream(PNG));
        for (String key : List.of("2026/12/inline-2026-12-30/u-l.png", "documents/2026/12/inline-2026-12-30/u-l.png")) {
            assertThat(images.read(key).mimeType()).isEqualTo("image/png");
        }
        for (String key : List.of("2026/12/DOC-SOP-1/u-a.png", "2026/12/inline-2026-12-30/../DOC-1/a.png", "../2026/12/inline-2026-12-30/a.png", "2026/12/inline-2026-12-30/x/a.png", "")) {
            assertThatThrownBy(() -> images.read(key)).hasMessageContaining("no such picture");
        }
    }
}
