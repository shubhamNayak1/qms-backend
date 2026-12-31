package com.qms.common.product;

import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.scheduling.annotation.Scheduled;

import static org.assertj.core.api.Assertions.assertThat;

class ProductJobAspectTest {

    @PartOf(Product.LMS)
    static class Job {
        int nights, reminders;
        @Scheduled(cron = "0 0 1 * * *") public void night() { nights++; }
        @Scheduled(cron = "0 0 2 * * *") @PartOf({}) public void shared() { reminders++; }
        public int nights() { return nights; }
        public int reminders() { return reminders; }
    }

    @Test
    void aJobRunsOnlyWithItsProduct() {
        assertThat(run("DMS").nights()).isZero();
        assertThat(run("DMS,LMS").nights()).isOne();
    }

    @Test
    void aSharedJobAlwaysRuns() { assertThat(run("DMS").reminders()).isOne(); }

    private static Job run(String products) {
        AspectJProxyFactory f = new AspectJProxyFactory(new Job());
        f.setProxyTargetClass(true);
        f.addAspect(new ProductJobAspect(new Products(products)));
        Job job = f.getProxy();
        job.night();
        job.shared();
        return job;
    }
}
