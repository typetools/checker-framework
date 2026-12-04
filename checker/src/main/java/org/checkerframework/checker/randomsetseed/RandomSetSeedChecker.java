package org.checkerframework.checker.randomsetseed;

import java.util.Random;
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
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 */
@RelevantJavaTypes(Random.class)
@SuppressWarningsPrefix("randomsetseed")
public class RandomSetSeedChecker extends BaseTypeChecker {
  /** Creates a RandomSetSeedChecker. */
  public RandomSetSeedChecker() {}
}
