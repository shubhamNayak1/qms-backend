package com.qms.common.product;

import com.qms.module.lms.overview.LmsBell;
import com.qms.module.notification.service.BellSource;
import com.qms.module.qms.overview.QmsBell;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductsTest {

    @Test
    void readsTheSetting() {
        assertThat(new Products(" dms , QMS,").active()).containsExactlyInAnyOrder(Product.DMS, Product.QMS);
        assertThatThrownBy(() -> new Products("DMS,LSM")).hasMessageContaining("LSM");
        assertThatThrownBy(() -> new Products(" , ")).hasMessageContaining("empty");
    }

    @Test
    void theNameFollowsWhatWasBought() {
        assertThat(new Products("QMS,DMS,LMS").appName()).isEqualTo("Baseras QMS");
        assertThat(new Products("DMS").appName()).isEqualTo("Baseras DMS");
        assertThat(new Products("LMS,DMS").appName()).isEqualTo("Baseras DMS & LMS");
    }

    @Test
    void permissionsFollowTheirProduct() {
        Products dms = new Products("DMS");
        assertThat(dms.allowsPermission("DMS", "DMS_VIEW")).isTrue();
        assertThat(dms.allowsPermission("QMS_CAPA", "CAPA_VIEW")).isFalse();
        assertThat(dms.allowsPermission("MOD", "MOD_LMS")).isFalse();
        assertThat(dms.allowsPermission("MOD", "MOD_DMS")).isTrue();
        assertThat(dms.allowsPermission("REPORT", "REPORT_VIEW")).isTrue();
        assertThat(dms.allowsPermission(null, null)).isTrue();
    }

    @Test
    void areasFollowTheirProduct() {
        Products lms = new Products("LMS");
        for (String off : new String[]{"CAPA", "QMS", "QMS_LOG", "MANAGEMENT_REVIEW", "RECORD_DUE_SOON", "WORKFLOW_SUBMIT", "DOCUMENTS", "DOCUMENT_COPIES"}) {
            assertThat(lms.hasArea(off)).as(off).isFalse();
        }
        for (String on : new String[]{"TRAINING", "LMS_ENROLLMENT", "COMMON", "REPORTS", "USER", "AUDIT_TRAIL", "WEEKLY_DIGEST"}) {
            assertThat(lms.hasArea(on)).as(on).isTrue();
        }
        assertThatThrownBy(() -> lms.requireArea("CAPA")).hasMessageContaining("QMS");
    }

    @Test
    void aSharedPageAsksOnlyTheProductsThatAreOn() {
        BellSource qms = new QmsBell(null, null, null, null, null, null, null, null, null, null, null, null, null), lms = new LmsBell(null, null, null, null, null);
        assertThat(new Products("LMS").activeParts(List.of(qms, lms))).containsExactly(lms);
        assertThat(new Products("LMS,QMS").activeParts(List.of(qms, lms))).containsExactly(qms, lms);
    }

    /** An endpoint under a product's address has to need that product; the pictures in text fields are the one exception. */
    @Test
    void everyProductAddressBelongsToItsProduct() throws Exception {
        var scan = new ClassPathScanningCandidateComponentProvider(false);
        scan.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<String> open = new ArrayList<>();
        for (BeanDefinition bean : scan.findCandidateComponents("com.qms")) {
            Class<?> type = Class.forName(bean.getBeanClassName());
            RequestMapping at = type.getAnnotation(RequestMapping.class);
            String path = at == null || at.value().length == 0 ? "" : at.value()[0];
            Set<Product> needed = Product.neededBy(type);
            for (Product p : Product.values()) {
                if (path.startsWith("/api/v1/" + p.name().toLowerCase()) && !needed.contains(p)) open.add(path);
            }
        }
        assertThat(open).containsExactly("/api/v1/dms/inline-images");
    }
}
