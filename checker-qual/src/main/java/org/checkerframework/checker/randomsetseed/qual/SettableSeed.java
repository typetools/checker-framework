package org.checkerframework.checker.randomsetseed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * Calling {@link java.util.Random#setSeed(long)} on this {@link java.util.Random} does not throw
 * {@link UnsupportedOperationException}.
 *
 * <p>This is the bottom qualifier in the RandomSetSeed hierarchy.
 *
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf(MaybeSettableSeed.class)
public @interface SettableSeed {}
