package com.qms.module.dms.copy;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.AccessLevel;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** The single row of DMS settings. */
@Entity
@Table(name = "dms_settings")
@Getter @Setter @NoArgsConstructor
public class DmsSettings {
    @Id private Long id = 1L;
    /** Comma-separated names of types and access levels that can only be read on screen. */
    @Column(name = "no_download_categories", nullable = false) private String noDownloadCategories = "";
    @Column(name = "no_download_levels",     nullable = false) private String noDownloadLevels = "";
    @Column(name = "copy_return_days",       nullable = false) private Integer copyReturnDays = 7;
    public enum StampPosition { DIAGONAL, MIDDLE, TOP }
    public enum StampSize { SMALL, MEDIUM, LARGE }
    public enum LogoPosition { NONE, LEFT, CENTER, RIGHT }
    public enum WatermarkType { NONE, USER_STAMP, TEXT, LOGO }
    @Enumerated(EnumType.STRING) @Column(name = "stamp_position", nullable = false) private StampPosition stampPosition = StampPosition.DIAGONAL;
    @Enumerated(EnumType.STRING) @Column(name = "stamp_size", nullable = false) private StampSize stampSize = StampSize.LARGE;
    /** How strong the stamp is printed, in percent. */
    @Column(name = "stamp_strength", nullable = false) private Integer stampStrength = 20;
    /** Pictures are data addresses, or null. */
    @Column(name = "stamp_picture", columnDefinition = "TEXT") private String stampPicture;
    /** Not a part of the stamp. It is in the header of pages that have one, and at the top of the others. */
    @Column(name = "stamp_logo", columnDefinition = "TEXT") private String companyLogo;
    @Enumerated(EnumType.STRING) @Column(name = "logo_position", nullable = false) private LogoPosition logoPosition = LogoPosition.LEFT;
    @Column(name = "logo_height", nullable = false) private Integer logoHeight = 26;
    @Enumerated(EnumType.STRING) @Column(name = "watermark_type", nullable = false) private WatermarkType watermarkType = WatermarkType.NONE;
    @Column(name = "watermark_text") private String watermarkText;
    @Column(name = "watermark_strength", nullable = false) private Integer watermarkStrength = 18;
    @Column(name = "watermark_angle", nullable = false) private Integer watermarkAngle = 45;
    @Column(name = "updated_at") private LocalDateTime updatedAt;
    @Column(name = "updated_by") private String updatedBy;

    public boolean downloadOff(Document d) {
        return d.isEffective() && (list(noDownloadCategories).contains(d.getCategory())
                || (d.getAccessLevel() != null && list(noDownloadLevels).contains(d.getAccessLevel().name())));
    }

    static Set<String> list(String csv) {
        return Arrays.stream(csv.split(",")).filter(s -> !s.isBlank()).collect(Collectors.toCollection(TreeSet::new));
    }

    /** Who may download, and copies. */
    public record Rules(Set<String> noDownloadCategories, Set<AccessLevel> noDownloadLevels,
                        @jakarta.validation.constraints.NotNull(message = "Enter the number of days")
                        @jakarta.validation.constraints.Min(value = 1, message = "Allow at least 1 day")
                        @jakarta.validation.constraints.Max(value = 90, message = "Allow at most 90 days") Integer copyReturnDays) {
        /** For the audit trail. */
        @Override public String toString() {
            return "read on screen only: types " + noDownloadCategories + ", levels " + noDownloadLevels + "; days to return a copy " + copyReturnDays;
        }
    }

    /** What is drawn on the pages. */
    public record Look(@jakarta.validation.constraints.NotNull(message = "Choose where the stamp goes") StampPosition stampPosition,
                       @jakarta.validation.constraints.NotNull(message = "Choose the size of the stamp") StampSize stampSize,
                       @jakarta.validation.constraints.NotNull(message = "Choose how strong the stamp is")
                       @jakarta.validation.constraints.Min(value = 10, message = "The stamp needs at least 10 percent to be seen")
                       @jakarta.validation.constraints.Max(value = 60, message = "Above 60 percent the text can't be read") Integer stampStrength,
                       @jakarta.validation.constraints.Size(max = 400_000, message = "The stamp picture can have up to 300 KB")
                       @jakarta.validation.constraints.Pattern(regexp = "data:image/(png|jpeg);base64,[A-Za-z0-9+/=]+", message = "Use a PNG or JPG picture as stamp") String stampPicture,
                       @jakarta.validation.constraints.Size(max = 700_000, message = "The logo can have up to 500 KB")
                       @jakarta.validation.constraints.Pattern(regexp = "data:image/(png|jpeg);base64,[A-Za-z0-9+/=]+", message = "Use a PNG or JPG picture as logo") String companyLogo,
                       @jakarta.validation.constraints.NotNull(message = "Choose where the logo goes") LogoPosition logoPosition,
                       @jakarta.validation.constraints.NotNull(message = "Choose the size of the logo") @jakarta.validation.constraints.Min(value = 12, message = "The logo needs at least 12 points") @jakarta.validation.constraints.Max(value = 48, message = "The logo can have at most 48 points") Integer logoHeight,
                       @jakarta.validation.constraints.NotNull(message = "Choose a watermark, or none") WatermarkType watermarkType,
                       @jakarta.validation.constraints.Size(max = 120, message = "The watermark text can have up to 120 characters") String watermarkText,
                       @jakarta.validation.constraints.NotNull(message = "Choose how strong the watermark is") @jakarta.validation.constraints.Min(value = 5, message = "The watermark needs at least 5 percent") @jakarta.validation.constraints.Max(value = 60, message = "Above 60 percent the text can't be read") Integer watermarkStrength,
                       @jakarta.validation.constraints.NotNull(message = "Choose the angle of the watermark") Integer watermarkAngle) {
        /** For the audit trail, without the pictures themselves. */
        @Override public String toString() {
            return "stamp " + stampPosition + ", " + stampSize + ", " + stampStrength + "%, " + picture("stamp picture", stampPicture)
                    + "; " + picture("company logo", companyLogo) + ", " + logoPosition + ", " + logoHeight + " pt; watermark "
                    + watermarkType + (watermarkType == WatermarkType.TEXT ? " “" + watermarkText + "”" : "") + ", " + watermarkStrength + "%, " + watermarkAngle + "°";
        }

        private static String picture(String what, String data) { return data == null ? "no " + what : what + " of " + data.length() + " characters"; }

        public Style style() { return new Style(stampPosition, stampSize, stampStrength, stampPicture,
                logoPosition == LogoPosition.NONE ? null : companyLogo, logoPosition, logoHeight,
                new Watermark(watermarkType, watermarkText, watermarkStrength, watermarkAngle == 0 ? 0 : 45, companyLogo)); }
    }

    /** Everything that is drawn on a page besides its design. */
    public record Style(StampPosition position, StampSize size, int strength, String picture,
                        String logo, LogoPosition logoPosition, int logoHeight, Watermark watermark) {
        public byte[] logoBytes() { return bytes(logo); }
        public byte[] pictureBytes() { return bytes(picture); }
        public Style withoutPicture() { return new Style(position, size, strength, null, logo, logoPosition, logoHeight, watermark); }
    }

    public record Watermark(WatermarkType type, String text, int strength, int angle, String logo) {
        public byte[] logoBytes() { return bytes(logo); }
    }

    private static byte[] bytes(String data) { return data == null ? null : Base64.getDecoder().decode(data.substring(data.indexOf(',') + 1)); }

    public Rules rules() {
        return new Rules(list(noDownloadCategories),
                list(noDownloadLevels).stream().map(AccessLevel::valueOf).collect(Collectors.toCollection(TreeSet::new)), copyReturnDays);
    }

    public Look look() {
        return new Look(stampPosition, stampSize, stampStrength, stampPicture, companyLogo, logoPosition, logoHeight,
                watermarkType, watermarkText, watermarkStrength, watermarkAngle);
    }

    public void take(Look v) {
        stampPosition = v.stampPosition();
        stampSize = v.stampSize();
        stampStrength = v.stampStrength();
        stampPicture = v.stampPicture();
        companyLogo = v.companyLogo();
        logoPosition = v.logoPosition();
        logoHeight = v.logoHeight();
        watermarkType = v.watermarkType();
        watermarkText = v.watermarkText() == null || v.watermarkText().isBlank() ? null : v.watermarkText().trim();
        watermarkStrength = v.watermarkStrength();
        watermarkAngle = v.watermarkAngle() == 0 ? 0 : 45;
    }

    /** Notes who changed the settings, and when. */
    public void touch() {
        Authentication me = SecurityContextHolder.getContext().getAuthentication();
        updatedAt = ZoneIds.nowApp();
        updatedBy = me == null ? "SYSTEM" : me.getName();
    }
}
