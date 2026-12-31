package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** The permissions the server checks and the ones an admin sees must be the same list. */
class QmsPermissionListTest {

    private final String sql;

    QmsPermissionListTest() throws Exception {
        // V152 adds the verification review of deviations and incidents to the first list.
        sql = Files.readString(Path.of("src/main/resources/db/migration/V129__qms_permissions.sql"))
                + Files.readString(Path.of("src/main/resources/db/migration/V152__closing_route.sql"));
    }

    @Test
    void everyActionHasItsPermissionWithTheSameNameAndNothingIsExtra() {
        Set<String> inSql = new HashSet<>();
        Matcher m = Pattern.compile("\\('([A-Z0-9_]+)',\\s+'([^']+)',\\s+'(QMS_[A-Z_]+)'").matcher(sql);
        while (m.find()) inSql.add(m.group(1) + "|" + m.group(2) + "|" + m.group(3));

        Set<String> inCode = new HashSet<>();
        for (QmsRecordType t : QmsAction.recordTypes()) {
            for (QmsAction a : QmsAction.values()) {
                if (!a.existsFor(t)) continue;
                String code = a.permission(t);
                String module = "QMS_" + code.substring(0, code.length() - a.name().length() - 1);
                inCode.add(code + "|" + a.label(t) + "|" + module);
                assertThat(QmsAction.modules()).contains(module);
            }
        }
        assertThat(inCode).hasSize(146).isEqualTo(inSql);
    }

    @Test
    void everyPermissionGoesToSomeRoleAtTheStart() {
        String defaults = sql.substring(sql.indexOf("INSERT INTO role_permissions"));
        for (QmsRecordType t : QmsAction.recordTypes()) {
            for (QmsAction a : QmsAction.values()) {
                if (a.existsFor(t)) assertThat(defaults).containsPattern("[',]" + a.permission(t) + "[',]");
            }
        }
    }
}
