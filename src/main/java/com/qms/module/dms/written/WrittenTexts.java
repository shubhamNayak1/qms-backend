package com.qms.module.dms.written;

import com.qms.module.dms.text.TextReader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Reads the newest text of written documents for the search, for comparing and before they go to review. */
@Component
@RequiredArgsConstructor
public class WrittenTexts {

    private final WrittenTextRepository texts;

    public String plain(Long documentId) {
        String all = WrittenHtml.plain(sections(documentId));
        return all.length() > TextReader.MAX ? all.substring(0, TextReader.MAX) : all;
    }

    public List<String> empty(Long documentId) { return sections(documentId).stream().filter(s -> s.html().isEmpty()).map(Section::title).toList(); }

    private List<Section> sections(Long documentId) {
        return texts.findFirstByDocumentIdOrderByRevisionDesc(documentId).map(t -> Section.read(t.getSections())).orElse(List.of());
    }
}
