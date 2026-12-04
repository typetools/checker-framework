package org.checkerframework.checker.seed.qual;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.checkerframework.framework.qual.SubtypeOf;

/**
 * Calling {@link java.util.Random#setSeed(long)} on this random number generator will not throw
 * {@link UnsupportedOperationException}.
 *
 * <p>For example, {@code new Random()} is {@code @Seedable}, but {@code
 * ThreadLocalRandom.current()} is not.
 *
 * <p>This is the bottom qualifier of the Seed type system.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE_USE, ElementType.TYPE_PARAMETER})
@SubtypeOf(MaybeSeedable.class)
public @interface Seedable {}
