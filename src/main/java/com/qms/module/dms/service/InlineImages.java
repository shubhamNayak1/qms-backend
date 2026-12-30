package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Pictures inside the texts of records. The text only holds their address. */
@Service
@RequiredArgsConstructor
public class InlineImages {

    public static final String PATH = "/api/v1/dms/inline-images/";
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    /** The kinds every browser shows and the printed record can hold. */
    private static final Set<String> KINDS = Set.of("image/png", "image/jpeg", "image/gif");
    /** Only the folders of these pictures: the same storage holds documents and attachments with their own access rules. */
    private static final Pattern KEY = Pattern.compile("([\\w-]+/)?\\d{4}/\\d{2}/inline-\\d{4}-\\d{2}-\\d{2}/[\\w-][\\w.-]*");
    private static final Tika TIKA = new Tika();

    private final StorageService storage;

    public record Picture(byte[] bytes, String mimeType) {}

    /** @return the storage key */
    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) throw AppException.badRequest("Choose a picture.");
        if (file.getSize() > MAX_BYTES) throw AppException.badRequest("This picture is too large. Pictures can be up to 5 MB.");
        try {
            if (!KINDS.contains(TIKA.detect(file.getBytes()))) throw AppException.badRequest("This picture can't be used. Use PNG, JPG or GIF.");
        } catch (IOException e) {
            throw AppException.badRequest("This picture can't be read.");
        }
        return storage.store(file, "inline-" + LocalDate.now(ZoneIds.app()), UUID.randomUUID().toString());
    }

    public Picture read(String key) {
        if (key == null || !KEY.matcher(key).matches()) throw AppException.notFound("There is no such picture.");
        try (InputStream in = storage.retrieve(key)) {
            byte[] bytes = in.readAllBytes();
            String kind = TIKA.detect(bytes);
            if (!KINDS.contains(kind)) throw AppException.notFound("There is no such picture.");
            return new Picture(bytes, kind);
        } catch (IOException e) {
            throw AppException.internalError("The picture could not be read: " + e.getMessage());
        }
    }
}
