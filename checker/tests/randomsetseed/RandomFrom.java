// @below-java21-jdk-skip-test

import java.util.Random;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class RandomFrom {

  void from(@SettableSeed Random settable, Random maybe) {
    // :: error: (method.invocation)
    Random.from(new SplittableRandom()).setSeed(1);
    // The result of Random.from is @MaybeSettableSeed, even if its argument is a @SettableSeed
    // Random.
    // :: error: (method.invocation)
    Random.from(settable).setSeed(1);
    // :: error: (method.invocation)
    Random.from(maybe).setSeed(1);
  }

  // If its argument is not a Random, Random.from returns a wrapper whose setSeed always throws
  // UnsupportedOperationException, even if the argument is @SettableSeed.
  void fromSettableGenerator() {
    @SettableSeed RandomGenerator generator = () -> 4L;
    // :: error: (method.invocation)
    Random.from(generator).setSeed(1);
  }
}
