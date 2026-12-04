import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import org.checkerframework.checker.seed.qual.Seedable;

// A library accepts a caller-supplied Random and reseeds it.  The classes are modeled on
// junit-quickcheck's SourceOfRandomness and JUNG's KleinbergSmallWorld.Builder.
public class SeedLibraryPattern {

  static class SourceOfRandomness {
    private final Random delegate;

    SourceOfRandomness(Random delegate) {
      this.delegate = delegate;
      // :: error: [method.invocation]
      delegate.setSeed(delegate.nextLong());
    }

    void setSeed(long seed) {
      // :: error: [method.invocation]
      delegate.setSeed(seed);
    }
  }

  static class AnnotatedSourceOfRandomness {
    private final @Seedable Random delegate;

    AnnotatedSourceOfRandomness(@Seedable Random delegate) {
      this.delegate = delegate;
      delegate.setSeed(delegate.nextLong());
    }

    void setSeed(long seed) {
      delegate.setSeed(seed);
    }
  }

  static class Builder {
    private @Seedable Random random = new Random(0);

    Builder randomSeed(long seed) {
      this.random.setSeed(seed);
      return this;
    }

    Builder random(Random random) {
      // :: error: [assignment]
      this.random = random;
      this.random.setSeed(0);
      return this;
    }
  }

  void clients() {
    new SourceOfRandomness(ThreadLocalRandom.current());
    new AnnotatedSourceOfRandomness(new Random());
    // :: error: [argument]
    new AnnotatedSourceOfRandomness(ThreadLocalRandom.current());
  }
}
