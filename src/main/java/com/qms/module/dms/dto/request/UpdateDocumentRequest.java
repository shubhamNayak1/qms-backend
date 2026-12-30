package com.qms.module.dms.dto.request;

import com.qms.module.dms.enums.AccessLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

@Data
@Schema(description = "Update document metadata — null fields are ignored. File content cannot be changed; upload a new version instead.")
public class UpdateDocumentRequest {

    @Size(max = 300)
    private String title;

    private String description;
    private String department;
    private String tags;
    private AccessLevel accessLevel;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate effectiveDate;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate expiryDate;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate reviewDate;

    private String changeSummary;
    private Boolean isControlled;
    private Long ownerId;

    @Size(max = 150) private String site;
    @Size(max = 150) private String process;
    private com.qms.module.dms.enums.RiskLevel riskLevel;
    @Size(max = 100) private String retentionCategory;
    /** Where the paper original is, when there is no file. */
    @Size(max = 300) private String paperLocation;
    @Schema(description = "True empties the risk level")
    private boolean clearRiskLevel;

    @Schema(description = "Dates to empty: effectiveDate, expiryDate, reviewDate (a null date above means 'unchanged')")
    private java.util.Set<String> clearDates;

    @jakarta.validation.constraints.Size(max = 150) private String publisher;
    @jakarta.validation.constraints.Size(max = 100) private String edition;
    @jakarta.validation.constraints.Pattern(regexp = "|https?://\\S+", message = "The link starts with http:// or https://")
    @jakarta.validation.constraints.Size(max = 500) private String sourceLink;
}
