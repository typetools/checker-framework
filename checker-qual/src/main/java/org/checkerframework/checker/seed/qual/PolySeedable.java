package org.checkerframework.checker.seed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.PolymorphicQualifier;

/**
 * A polymorphic qualifier for the Seed type system.
 *
 * <p>When used on a method, the result is {@code @Seedable} if and only if every argument or
 * receiver annotated with {@code @PolySeedable} is {@code @Seedable}.
 *
 * @checker_framework.manual #qualifier-polymorphism Qualifier polymorphism
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@PolymorphicQualifier(MaybeSeedable.class)
public @interface PolySeedable {}
