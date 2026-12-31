package com.qms.common.product;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Component;

/** Timed jobs and event listeners of a product that is off do nothing. */
@Aspect
@Component
@RequiredArgsConstructor
public class ProductJobAspect {

    private final Products products;

    @Around("@annotation(org.springframework.scheduling.annotation.Scheduled)"
            + " || @annotation(org.springframework.context.event.EventListener)"
            + " || @annotation(org.springframework.transaction.event.TransactionalEventListener)")
    public Object run(ProceedingJoinPoint job) throws Throwable {
        Class<?> type = AopUtils.getTargetClass(job.getTarget());
        boolean off = products.missingFor(type, ((MethodSignature) job.getSignature()).getMethod()) != null;
        return off ? null : job.proceed();
    }
}
