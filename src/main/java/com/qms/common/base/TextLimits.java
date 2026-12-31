package com.qms.common.base;

import com.qms.common.exception.AppException;
import jakarta.persistence.Column;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Names the boxes whose text does not fit. The database only says that something is too long, not what, so its
 * own limits are read once at the start and compared before a row is saved.
 */
@Slf4j
public class TextLimits {

    private record Text(Field field, String label, int max) {}

    /** "table.column" and how many characters it takes. */
    private static volatile Map<String, Integer> limits = Map.of();
    private static final Map<Class<?>, List<Text>> TEXTS = new ConcurrentHashMap<>();

    @Component
    @lombok.RequiredArgsConstructor
    static class Reader {
        private final JdbcTemplate jdbc;

        @EventListener(ApplicationReadyEvent.class)
        void read() {
            try {
                Map<String, Integer> found = new HashMap<>();
                jdbc.query("SELECT table_name, column_name, character_maximum_length FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND character_maximum_length IS NOT NULL",
                        rs -> { found.put(rs.getString(1) + "." + rs.getString(2), rs.getInt(3)); });
                TEXTS.clear();
                limits = found;
            } catch (org.springframework.dao.DataAccessException ex) {
                log.warn("Text limits could not be read; the database still enforces them: {}", ex.getMessage());
            }
        }
    }

    @PrePersist
    @PreUpdate
    void check(Object row) throws IllegalAccessException {
        if (limits.isEmpty()) return;
        List<String> tooLong = new ArrayList<>();
        for (Text t : TEXTS.computeIfAbsent(row.getClass(), TextLimits::textsOf)) {
            String value = (String) t.field().get(row);
            if (value == null) continue;
            int length = value.codePointCount(0, value.length());
            if (length > t.max()) tooLong.add(t.label() + ": at most " + t.max() + " characters, you have " + length + ".");
        }
        if (!tooLong.isEmpty()) throw AppException.badRequest("Please shorten: " + String.join(" ", tooLong));
    }

    private static List<Text> textsOf(Class<?> type) {
        Table table = type.getAnnotation(Table.class);
        if (table == null) return List.of();
        List<Text> out = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
                String words = f.getName().replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT);
                Column column = f.getAnnotation(Column.class);
                String name = column != null && !column.name().isEmpty() ? column.name() : words.replace(' ', '_');
                Integer max = limits.get(table.name() + "." + name);
                if (max == null) continue;
                f.setAccessible(true);
                out.add(new Text(f, Character.toUpperCase(words.charAt(0)) + words.substring(1), max));
            }
        }
        return out;
    }
}
