package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.copy.DmsSettingsRepository;
import com.qms.module.dms.copy.DocumentCopy;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.DocumentCopyType;
import com.qms.module.dms.service.DmsCopyWatermarkService.Mark;
import com.qms.module.dms.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UriUtils;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Files that leave the system: read from storage, checked, and marked with what they are. */
@Component
@RequiredArgsConstructor
public class DocumentFiles {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY  = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final StorageService          storage;
    private final FileValidator           validator;
    private final DmsCopyWatermarkService stamps;
    private final DmsSettingsRepository   settings;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    public static boolean isPdf(Document doc) {
        return doc.getMimeType() != null && doc.getMimeType().toLowerCase(Locale.ROOT).contains("pdf");
    }

    /** The stored file, exactly as it was uploaded: a file that changed in storage is not handed out. */
    public byte[] original(Document doc) {
        byte[] bytes;
        try (InputStream in = storage.retrieve(doc.getStorageKey())) {
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw AppException.internalError("The file could not be read: " + e.getMessage());
        }
        validator.verifyChecksum(bytes, doc.getSha256Checksum());
        return bytes;
    }

    /** What an ordinary download or a look on screen gives. */
    public byte[] marked(Document doc, String viewer) {
        String made = title(doc);
        String by = " · " + TIME.format(ZoneIds.nowApp()) + " · " + viewer + " · ";
        return stamps.stamp(original(doc), doc.isEffective()
                ? new Mark("UNCONTROLLED COPY", Color.GRAY,
                        List.of(made, "UNCONTROLLED COPY" + by + "Check the current version in the DMS before use"), link(doc))
                : new Mark("NOT EFFECTIVE - DO NOT USE", new Color(176, 32, 32),
                        List.of(made, "NOT EFFECTIVE" + by + "Only for writing and approving this version"), link(doc)), settings.current().view().style());
    }

    /** A page with the stamp of an ordinary download, to try the settings out. */
    public byte[] sample(DmsSettings.Style style) {
        return stamps.stamp(stamps.samplePage(), new Mark("UNCONTROLLED COPY", Color.GRAY,
                List.of("DOC-SOP-0001 v1.0 · Cleaning of the mixing room", "UNCONTROLLED COPY · " + TIME.format(ZoneIds.nowApp()) + " · Check the current version in the DMS before use"),
                site() + "/dms"), style);
    }

    private static String title(Document doc) {
        return doc.getDocNumber() + " v" + doc.getVersion() + " · "
                + (Boolean.TRUE.equals(doc.getTemporary()) ? "TEMPORARY, valid until " + doc.getExpiryDate() + " · " : "") + doc.getTitle();
    }

    /** One issued copy, with its number. */
    public byte[] copy(Document doc, DocumentCopy c) {
        String label = c.getType().label().toUpperCase(Locale.ROOT);
        String second = label + " " + c.getCopyNumber() + (c.place().isBlank() ? "" : " · " + c.place())
                + " · issued " + DAY.format(c.getIssuedAt()) + " by " + c.getIssuedByName()
                + (c.getExpiresOn() == null ? "" : " · valid until " + DAY.format(c.getExpiresOn()));
        Color colour = c.getType() == DocumentCopyType.CONTROLLED || c.getType() == DocumentCopyType.MASTER
                ? new Color(176, 32, 32) : new Color(64, 96, 160);
        String number = c.getCopyNumber().substring(c.getCopyNumber().lastIndexOf('/') + 1);
        return stamps.stamp(original(doc), new Mark(label + " " + number, colour,
                List.of(title(doc), second),
                site() + "/dms/check?c=" + c.getCheckCode()), settings.current().view().style());
    }

    public byte[] copies(Document doc, List<DocumentCopy> copies) {
        return stamps.join(copies.stream().map(c -> copy(doc, c)).toList());
    }

    /** Leads to the page that says whether this version is still current. */
    private String link(Document doc) {
        return site() + "/dms/check?d=" + UriUtils.encodeQueryParam(doc.getDocNumber(), StandardCharsets.UTF_8) + "&v=" + doc.getVersion();
    }

    /** The address people use the application at: where this request came from, or the configured one. */
    public String site() {
        // Only addresses the CORS settings allow get this far with an Origin.
        String origin = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r
                ? r.getRequest().getHeader(HttpHeaders.ORIGIN) : null;
        return origin != null && origin.startsWith("http") ? origin : baseUrl;
    }

    public static ResponseEntity<byte[]> answer(byte[] bytes, String name, String mimeType, boolean onScreen, HttpHeaders extra) {
        ContentDisposition.Builder d = onScreen ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok().headers(extra)
                .header(HttpHeaders.CONTENT_DISPOSITION, d.filename(name, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(mimeType)).contentLength(bytes.length).body(bytes);
    }
}
