package org.checkerframework.checker.randomsetseed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.DefaultQualifierInHierarchy;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * The top qualifier in the RandomSetSeed hierarchy. Calling {@link java.util.Random#setSeed(long)}
 * on this {@link java.util.Random} might throw {@link UnsupportedOperationException}. The checker
 * issues an error wherever {@code setSeed} is called on a {@code @MaybeSettableSeed} expression.
 *
 * <p>This is the default qualifier for unannotated types.
 *
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf({})
@DefaultQualifierInHierarchy
public @interface MaybeSettableSeed {}
