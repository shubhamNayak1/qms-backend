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
}
