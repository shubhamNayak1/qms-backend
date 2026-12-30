package com.qms.module.dms.repository;

import com.qms.module.dms.enums.DocumentStatus;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** What the document search can be narrowed by. Everything is optional. */
@Data
public class DocumentFilter {
    public enum Copies { ANY, NONE, RECALLED }

    private DocumentStatus status;
    private String category;
    private String department;
    private Long ownerId;
    private String version;
    /** Title, number, tags, process or site. */
    private String search;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate effectiveFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate effectiveTo;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate reviewFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) private LocalDate reviewTo;
    /** Outstanding copies: some, none, or some that were recalled. */
    private Copies copies;
    /** Everyday lists leave the archive out; these look at it, at legal holds, or at closed documents past their retention time. */
    public enum Keep { ARCHIVED, ON_HOLD, RETENTION_ENDED }
    private Keep keep;
    /** Look for the search words inside the files as well. */
    private boolean inText;
    private boolean favourites;
    /** Set by DocumentService: whose favourites, and the documents whose files hold the words. */
    private Long userId;
    private java.util.Set<Long> textMatches;
}
