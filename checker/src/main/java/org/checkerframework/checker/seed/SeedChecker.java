package org.checkerframework.checker.seed;

import java.util.Random;
import java.util.random.RandomGenerator;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.RelevantJavaTypes;
import org.checkerframework.framework.source.SuppressWarningsPrefix;

/**
 * A type-checker that warns, at compile time, if a program might throw {@link
 * UnsupportedOperationException} at run time due to calling {@link Random#setSeed(long)} on a
 * random number generator that does not support it, such as {@code ThreadLocalRandom.current()}.
 *
 * <p>{@code @Seedable} random number generators support {@code setSeed}; {@code @MaybeSeedable}
 * ones, the default, might not. The JDK specifications are in {@code jdk.astub}, which the
 * framework loads automatically.
 *
 * <p>This checker is independent of the Modifiability Checker. It applies the same idea -- a
 * capability that is fixed when an object is created -- to an optional operation that is unrelated
 * to collections.
 */
@RelevantJavaTypes({Random.class, RandomGenerator.class})
@SuppressWarningsPrefix({"seedable", "seed"})
public class SeedChecker extends BaseTypeChecker {
  /** Creates a SeedChecker. */
  public SeedChecker() {}
}
