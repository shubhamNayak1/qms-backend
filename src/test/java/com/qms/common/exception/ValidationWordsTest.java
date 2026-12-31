package com.qms.common.exception;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ValidationWordsTest {

    @Test
    void theMessageNamesTheBoxAndTheReason() {
        Map<String, String> errors = new LinkedHashMap<>();
        errors.put("title", "Title must not exceed 255 characters");
        errors.put("batchNumber", "size must be between 0 and 50");
        errors.put("steps[1].departmentId", "must not be null");
        assertThat(GlobalExceptionHandler.inWords(errors)).isEqualTo(
                "Please correct: Title must not exceed 255 characters. Batch number: at most 50 characters. Steps 2, department: must be filled in.");
    }
}
