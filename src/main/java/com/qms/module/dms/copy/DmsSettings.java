package com.qms.module.dms.copy;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.AccessLevel;
import jakarta.persistence.*;
import lombok.*;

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
    public enum StampPosition { DIAGONAL, TOP }
    public enum StampSize { SMALL, MEDIUM, LARGE }
    @Enumerated(EnumType.STRING) @Column(name = "stamp_position", nullable = false) private StampPosition stampPosition = StampPosition.DIAGONAL;
    @Enumerated(EnumType.STRING) @Column(name = "stamp_size", nullable = false) private StampSize stampSize = StampSize.LARGE;
    /** How strong the stamp is printed, in percent. */
    @Column(name = "stamp_strength", nullable = false) private Integer stampStrength = 20;
    /** A small picture as a data address, or null. */
    @Column(name = "stamp_logo", columnDefinition = "TEXT") private String stampLogo;
    @Column(name = "updated_at") private LocalDateTime updatedAt;
    @Column(name = "updated_by") private String updatedBy;

    public boolean downloadOff(Document d) {
        return d.isEffective() && (list(noDownloadCategories).contains(d.getCategory())
                || (d.getAccessLevel() != null && list(noDownloadLevels).contains(d.getAccessLevel().name())));
    }

    static Set<String> list(String csv) {
        return Arrays.stream(csv.split(",")).filter(s -> !s.isBlank()).collect(Collectors.toCollection(TreeSet::new));
    }

    /** What the admin screen reads and writes. */
    public record View(Set<String> noDownloadCategories, Set<AccessLevel> noDownloadLevels,
                       @jakarta.validation.constraints.NotNull(message = "Enter the number of days")
                       @jakarta.validation.constraints.Min(value = 1, message = "Allow at least 1 day")
                       @jakarta.validation.constraints.Max(value = 90, message = "Allow at most 90 days") Integer copyReturnDays,
                       @jakarta.validation.constraints.NotNull(message = "Choose where the stamp goes") StampPosition stampPosition,
                       @jakarta.validation.constraints.NotNull(message = "Choose the size of the stamp") StampSize stampSize,
                       @jakarta.validation.constraints.NotNull(message = "Choose how strong the stamp is")
                       @jakarta.validation.constraints.Min(value = 10, message = "The stamp needs at least 10 percent to be seen")
                       @jakarta.validation.constraints.Max(value = 60, message = "Above 60 percent the text can't be read") Integer stampStrength,
                       @jakarta.validation.constraints.Size(max = 400_000, message = "The logo can have up to 300 KB")
                       @jakarta.validation.constraints.Pattern(regexp = "data:image/(png|jpeg);base64,[A-Za-z0-9+/=]+", message = "Use a PNG or JPG picture as logo") String stampLogo) {
        /** For the audit trail, without the picture itself. */
        @Override public String toString() {
            return "read on screen only: types " + noDownloadCategories + ", levels " + noDownloadLevels + "; days to return a copy " + copyReturnDays
                    + "; stamp " + stampPosition + ", " + stampSize + ", " + stampStrength + "%, " + (stampLogo == null ? "no logo" : "logo of " + stampLogo.length() + " characters");
        }

        public Style style() { return new Style(stampPosition, stampSize, stampStrength, stampLogo); }
    }

    /** How stamps look. */
    public record Style(StampPosition position, StampSize size, int strength, String logo) {
        public byte[] logoBytes() { return logo == null ? null : java.util.Base64.getDecoder().decode(logo.substring(logo.indexOf(',') + 1)); }
    }

    public View view() {
        return new View(list(noDownloadCategories),
                list(noDownloadLevels).stream().map(AccessLevel::valueOf).collect(Collectors.toCollection(TreeSet::new)), copyReturnDays,
                stampPosition, stampSize, stampStrength, stampLogo);
    }
}
