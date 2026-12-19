package com.qms.module.admin.pdftemplate.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_pdf_template",
       uniqueConstraints = @UniqueConstraint(columnNames = {"module"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PdfTemplate extends BaseEntity {

    @Column(name = "module",         nullable = false, length = 40)  private String module;
    @Column(name = "cover_title",    length = 200)                    private String coverTitle;
    @Column(name = "cover_subtitle", length = 200)                    private String coverSubtitle;
    @Column(name = "header_line",    length = 200)                    private String headerLine;
    @Column(name = "footer_line",    length = 400)                    private String footerLine;

    @Column(name = "include_cover", nullable = false) @Builder.Default
    private Boolean includeCover = Boolean.FALSE;

    @Column(name = "enabled", nullable = false) @Builder.Default
    private Boolean enabled = Boolean.TRUE;

    // ── Branding (V120) ──────────────────────────────────────────────
    /** Logo as a data URL (PNG / JPEG). Empty = use the COMMON template's logo. */
    @Column(name = "logo_data", columnDefinition = "TEXT") private String logoData;
    /** NONE | HEADER_LEFT | HEADER_CENTER | HEADER_RIGHT */
    @Column(name = "logo_position", nullable = false, length = 20) @Builder.Default private String logoPosition = "HEADER_LEFT";
    /** Logo height in points. */
    @Column(name = "logo_height", nullable = false) @Builder.Default private Integer logoHeight = 28;

    /** Header / footer text slots. Placeholders: {company} {title} {module} {record} {date} {user}. */
    @Column(name = "header_left", length = 200)   private String headerLeft;
    @Column(name = "header_center", length = 200) private String headerCenter;
    @Column(name = "header_right", length = 200)  private String headerRight;
    @Column(name = "header_rule", nullable = false) @Builder.Default private Boolean headerRule = Boolean.TRUE;
    @Column(name = "footer_left", length = 400)   private String footerLeft;
    @Column(name = "footer_center", length = 200) private String footerCenter;
    @Column(name = "footer_right", length = 200)  private String footerRight;
    @Column(name = "footer_rule", nullable = false) @Builder.Default private Boolean footerRule = Boolean.TRUE;

    /** NONE | FOOTER_LEFT | FOOTER_CENTER | FOOTER_RIGHT | HEADER_RIGHT */
    @Column(name = "page_number_position", nullable = false, length = 20) @Builder.Default private String pageNumberPosition = "FOOTER_RIGHT";
    /** e.g. "Page {n} of {total}", "{n} / {total}", "{n}" */
    @Column(name = "page_number_format", nullable = false, length = 40) @Builder.Default private String pageNumberFormat = "Page {n} of {total}";

    /** NONE | TEXT | LOGO | USER_STAMP (viewer name + time) */
    @Column(name = "watermark_type", nullable = false, length = 20) @Builder.Default private String watermarkType = "USER_STAMP";
    @Column(name = "watermark_text", length = 120) private String watermarkText;
    /** 5–60 percent */
    @Column(name = "watermark_opacity", nullable = false) @Builder.Default private Integer watermarkOpacity = 18;
    /** 0 or 45 degrees */
    @Column(name = "watermark_angle", nullable = false) @Builder.Default private Integer watermarkAngle = 45;
    /** Colour of the header / footer lines, #RRGGBB */
    @Column(name = "accent_color", nullable = false, length = 9) @Builder.Default private String accentColor = "#1F4E79";
}
