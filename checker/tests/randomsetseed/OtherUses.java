import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.LongConsumer;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

// Uses of setSeed other than a direct call, and qualifiers in other locations.
public class OtherUses {

  void boundMethodReference(@SettableSeed Random settable) {
    // :: error: (methodref.receiver.bound)
    LongConsumer c1 = ThreadLocalRandom.current()::setSeed;
    LongConsumer c2 = new Random()::setSeed;
    LongConsumer c3 = settable::setSeed;
  }

  void unboundMethodReference() {
    // :: error: (methodref.receiver)
    BiConsumer<Random, Long> f1 = Random::setSeed;
    BiConsumer<@SettableSeed Random, Long> f2 = Random::setSeed;
  }

  void cast() {
    // :: warning: (cast.unsafe)
    Random r = (@SettableSeed Random) ThreadLocalRandom.current();
    r.setSeed(1);
  }

  <T extends Random> void typeVariable(T t) {
    // :: error: (method.invocation)
    t.setSeed(1);
  }

  <T extends @SettableSeed Random> void settableTypeVariable(T t) {
    t.setSeed(1);
  }

  static class Unsettable extends Random {
    private boolean initialized;

    Unsettable() {
      super();
      initialized = true;
    }

    @Override
    public void setSeed(long seed) {
      if (initialized) {
        throw new UnsupportedOperationException();
      }
    }
  }

  // An annotation on a class declaration makes the implicit constructor's result @SettableSeed,
  // so the framework requires the super() call to be @SettableSeed.
  @SettableSeed
  // :: error: (super.invocation)
  static class SettableDeclaration extends Unsettable {}

  static class SettableOverridesUnsettable extends Unsettable {
    @SettableSeed
    SettableOverridesUnsettable() {
      super();
    }

    @Override
    public void setSeed(long seed) {}

    class Inner {
      void reseed() {
        // The type of `SettableOverridesUnsettable.super` is the type of Unsettable.
        // :: error: (method.invocation)
        SettableOverridesUnsettable.super.setSeed(1);
      }
    }
  }
}
