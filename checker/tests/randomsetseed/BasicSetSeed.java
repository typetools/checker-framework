import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import org.checkerframework.checker.randomsetseed.qual.MaybeSettableSeed;
import org.checkerframework.checker.randomsetseed.qual.PolySettableSeed;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class BasicSetSeed {

  void newRandom() {
    new Random().setSeed(1);
    new Random(42).setSeed(1);
    Random r = new Random();
    r.setSeed(1);
    @SettableSeed Random r2 = new Random(42);
    r2.setSeed(1);
  }

  void threadLocalRandom() {
    // :: error: (method.invocation)
    ThreadLocalRandom.current().setSeed(1);
    ThreadLocalRandom tlr = ThreadLocalRandom.current();
    // :: error: (method.invocation)
    tlr.setSeed(1);
    Random r = ThreadLocalRandom.current();
    // :: error: (method.invocation)
    r.setSeed(1);
    // :: error: (argument)
    requiresSettable(ThreadLocalRandom.current());
    // :: error: (assignment)
    @SettableSeed Random r2 = ThreadLocalRandom.current();
  }

  void unannotatedParameter(Random r) {
    // :: error: (method.invocation)
    r.setSeed(1);
  }

  void settableParameter(@SettableSeed Random r) {
    r.setSeed(1);
  }

  void maybeSettableParameter(@MaybeSettableSeed Random r) {
    // :: error: (method.invocation)
    r.setSeed(1);
    // :: error: (argument)
    requiresSettable(r);
  }

  void requiresSettable(@SettableSeed Random r) {
    r.setSeed(1);
  }

  void passing(@SettableSeed Random settable) {
    requiresSettable(settable);
    requiresSettable(new Random());
    requiresSettable(null);
  }

  @SettableSeed Random field = new Random();

  @MaybeSettableSeed Random maybeField = new Random();

  void fields() {
    field.setSeed(1);
    // :: error: (method.invocation)
    maybeField.setSeed(1);
    // :: error: (assignment)
    field = ThreadLocalRandom.current();
  }

  @SettableSeed
  Random returnsSettable() {
    return new Random();
  }

  @SettableSeed
  Random returnsTlr() {
    // :: error: (return)
    return ThreadLocalRandom.current();
  }

  static @PolySettableSeed Random identity(@PolySettableSeed Random r) {
    return r;
  }

  void poly(@SettableSeed Random settable, Random maybe) {
    identity(settable).setSeed(1);
    identity(new Random()).setSeed(1);
    // :: error: (method.invocation)
    identity(maybe).setSeed(1);
    // :: error: (method.invocation)
    identity(ThreadLocalRandom.current()).setSeed(1);
  }

  void secureRandom() throws NoSuchAlgorithmException {
    new SecureRandom().setSeed(1);
    new SecureRandom(new byte[] {1, 2, 3}).setSeed(1);
    SecureRandom.getInstance("SHA1PRNG").setSeed(1);
    SecureRandom.getInstanceStrong().setSeed(1);
    SecureRandom sr = SecureRandom.getInstance("SHA1PRNG");
    sr.setSeed(1);
    requiresSettable(sr);
  }

  // Every use of SecureRandom is @SettableSeed.
  void secureRandomParameter(SecureRandom sr) {
    sr.setSeed(1);
    requiresSettable(sr);
    // setSeed(byte[]) is not Random.setSeed(long), and it never throws
    // UnsupportedOperationException.
    sr.setSeed(new byte[] {1});
  }

  // A subclass of SecureRandom must be declared @SettableSeed.
  // :: error: (declaration.inconsistent.with.extends.clause)
  static class UndeclaredSecureRandom extends SecureRandom {}

  @SettableSeed
  static class ThrowingSecureRandom extends SecureRandom {
    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      throw new UnsupportedOperationException();
    }
  }
}
