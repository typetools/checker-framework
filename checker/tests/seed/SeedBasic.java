import java.security.SecureRandom;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import org.checkerframework.checker.seed.qual.PolySeedable;
import org.checkerframework.checker.seed.qual.Seedable;

public class SeedBasic {

  Random unannotatedField = new Random();
  @Seedable Random seedableField = new Random(42);

  void constructors() {
    new Random().setSeed(1);
    new Random(1).setSeed(2);
    Random r = new Random();
    r.setSeed(3);
  }

  void threadLocalRandom() {
    // :: error: [method.invocation]
    ThreadLocalRandom.current().setSeed(1);
    Random r = ThreadLocalRandom.current();
    // :: error: [method.invocation]
    r.setSeed(2);
    // :: error: [assignment]
    @Seedable Random s = ThreadLocalRandom.current();
    // Other operations are unaffected.
    ThreadLocalRandom.current().nextInt();
  }

  void wrapper(SplittableRandom splittable, @Seedable Random seedable, Random unknown) {
    // :: error: [method.invocation]
    Random.from(splittable).setSeed(1);
    Random.from(seedable).setSeed(2);
    // :: error: [method.invocation]
    Random.from(unknown).setSeed(3);
  }

  void parameters(Random unknown, @Seedable Random seedable) {
    // :: error: [method.invocation]
    unknown.setSeed(1);
    seedable.setSeed(2);
    unknown.nextInt();
  }

  void fields() {
    // :: error: [method.invocation]
    unannotatedField.setSeed(1);
    seedableField.setSeed(2);
  }

  void arguments() {
    parameters(ThreadLocalRandom.current(), new Random());
    // :: error: [argument]
    parameters(new Random(), ThreadLocalRandom.current());
  }

  void secureRandom(SecureRandom parameter) throws Exception {
    new SecureRandom().setSeed(1L);
    new SecureRandom(new byte[] {1}).setSeed(2L);
    SecureRandom.getInstanceStrong().setSeed(3L);
    SecureRandom.getInstance("SHA1PRNG").setSeed(4L);
    // Every use of SecureRandom is @Seedable.
    parameter.setSeed(5L);
    parameter.setSeed(new byte[] {6});
    @Seedable Random r = parameter;
  }

  // A subclass of SecureRandom must be declared @Seedable.
  // :: error: [declaration.inconsistent.with.extends.clause]
  static class UndeclaredSecureRandom extends SecureRandom {}

  static @Seedable class UnseedableSecureRandom extends SecureRandom {
    // :: error: [seedable.setseed.uoe]
    UnseedableSecureRandom() {}

    @Override
    public void setSeed(long seed) {
      throw new UnsupportedOperationException();
    }
  }

  static @PolySeedable Random identity(@PolySeedable Random r) {
    return r;
  }

  void polymorphism() {
    identity(new Random()).setSeed(1);
    // :: error: [method.invocation]
    identity(ThreadLocalRandom.current()).setSeed(2);
  }
}
