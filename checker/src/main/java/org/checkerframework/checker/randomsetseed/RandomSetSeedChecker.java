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
 * <p>The qualifiers are relevant to {@link Random} and to its subtypes and supertypes. A supertype
 * is {@code java.util.random.RandomGenerator}, the formal parameter type of {@code Random.from}:
 * the result of {@code Random.from} is {@code @SettableSeed} if its argument is. Another
 * implementation of {@code RandomGenerator}, such as {@code SplittableRandom}, is neither a subtype
 * nor a supertype of {@code Random}, so its type is {@code @MaybeSettableSeed}. The checker does
 * not name {@code RandomGenerator} in its {@link RelevantJavaTypes} annotation, because {@code
 * RandomGenerator} does not exist when the user compiles with {@code --release} 16 or earlier.
 *
 * @checker_framework.manual #random-set-seed-checker RandomSetSeed Checker
 */
@RelevantJavaTypes(Random.class)
@SuppressWarningsPrefix("randomsetseed")
public class RandomSetSeedChecker extends BaseTypeChecker {
  /** Creates a RandomSetSeedChecker. */
  public RandomSetSeedChecker() {}
}
