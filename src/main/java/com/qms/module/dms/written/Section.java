package com.qms.module.dms.written;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** One numbered part of a written document. */
public record Section(@NotBlank(message = "Every section needs a heading") @Size(max = 200, message = "A heading can have up to 200 characters") String title, String html) {

    private static final ObjectMapper JSON = new ObjectMapper();

    static String write(List<Section> sections) {
        try { return JSON.writeValueAsString(sections); } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    static List<Section> read(String json) {
        try { return JSON.readValue(json, new TypeReference<>() {}); } catch (JsonProcessingException ex) { throw new IllegalStateException("The stored text can't be read", ex); }
    }
}
