package com.qms.common.product;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The products a controller, job or listener needs; it works only when all of
 * them are on. Only for code whose package does not say it already. Empty means
 * every installation has it.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface PartOf {
    Product[] value();
}
