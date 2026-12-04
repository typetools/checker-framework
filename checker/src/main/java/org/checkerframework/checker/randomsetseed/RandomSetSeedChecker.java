package org.checkerframework.checker.randomsetseed;

import java.util.Random;
import java.util.random.RandomGenerator;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.RelevantJavaTypes;
import org.checkerframework.framework.source.SuppressWarningsPrefix;

/**
 * A type-checker that warns, at compile time, if a program might throw {@link
 * UnsupportedOperationException} at run time due to calling {@link Random#setSeed(long)}.
 *
 * <p>The checker enforces the RandomSetSeed type system, where calling {@code setSeed} on a
 * {@code @SettableSeed Random} does not throw {@link UnsupportedOperationException}, and calling it
 * on a {@code @MaybeSettableSeed Random} might.
 *
 * <p>The JDK annotations are in the stub file {@code jdk.astub}, which the framework loads
 * automatically. The qualifiers are also relevant to {@link RandomGenerator}, because the result of
 * {@link Random#from(RandomGenerator)} is {@code @SettableSeed} if its argument is.
 *
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 */
@RelevantJavaTypes({Random.class, RandomGenerator.class})
@SuppressWarningsPrefix("randomsetseed")
public class RandomSetSeedChecker extends BaseTypeChecker {
  /** Creates a RandomSetSeedChecker. */
  public RandomSetSeedChecker() {}
}
