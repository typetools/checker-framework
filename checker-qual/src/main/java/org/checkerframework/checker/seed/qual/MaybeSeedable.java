package org.checkerframework.checker.seed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.DefaultQualifierInHierarchy;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * The top qualifier of the Seed type system. The random number generator might or might not support
 * {@link java.util.Random#setSeed(long)}. The Seed Checker issues an error wherever {@code setSeed}
 * is called on a {@code @MaybeSeedable} expression.
 *
 * <p>This is the default qualifier for unannotated types.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf({})
@DefaultQualifierInHierarchy
public @interface MaybeSeedable {}
