// @below-java21-jdk-skip-test

import java.util.Random;
import java.util.SplittableRandom;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class RandomFrom {

  void from(@SettableSeed Random settable, Random maybe) {
    // :: error: (method.invocation)
    Random.from(new SplittableRandom()).setSeed(1);
    // Random.from returns its argument if the argument is a Random.
    Random.from(settable).setSeed(1);
    // :: error: (method.invocation)
    Random.from(maybe).setSeed(1);
  }
}
