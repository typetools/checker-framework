import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.MaybeSettableSeed;
import org.checkerframework.checker.randomsetseed.qual.PolySettableSeed;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class SubclassSetSeedOverride {

  // A @SettableSeed class whose setSeed throws UnsupportedOperationException.
  static class SettableButThrows extends Random {
    @SettableSeed
    SettableButThrows() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      throw new UnsupportedOperationException("no");
    }
  }

  static class MyUoe extends UnsupportedOperationException {}

  static class SettableButThrowsSubclass extends Random {
    @SettableSeed
    SettableButThrowsSubclass() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      throw (new MyUoe());
    }
  }

  // An exception that is created in setSeed counts, even if it is not the operand of `throw`.
  static class SettableThrowsVariable extends Random {
    @SettableSeed
    SettableThrowsVariable() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      UnsupportedOperationException e = new UnsupportedOperationException();
      throw e;
    }
  }

  // A throw within a lambda expression or a nested class is not part of setSeed.
  static class SettableWithNestedThrow extends Random {
    @SettableSeed
    SettableWithNestedThrow() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      Runnable r1 =
          () -> {
            throw new UnsupportedOperationException();
          };
      Runnable r2 =
          new Runnable() {
            @Override
            public void run() {
              throw new UnsupportedOperationException();
            }
          };
      super.setSeed(seed);
    }
  }

  // An unsettable class, modeled on ThreadLocalRandom:  its constructors are unannotated, and its
  // setSeed throws after construction.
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

  // The receiver of an override of setSeed defaults to @SettableSeed.
  void callUnsettable(Unsettable u, @SettableSeed Unsettable su) {
    // :: error: (method.invocation)
    u.setSeed(1);
    // :: error: (method.invocation)
    new Unsettable().setSeed(1);
    su.setSeed(1);
  }

  // An override of setSeed must not weaken its receiver's qualifier.
  static class WeakReceiver extends Random {
    @Override
    // :: error: (override.receiver)
    public void setSeed(@MaybeSettableSeed WeakReceiver this, long seed) {
      // :: error: (setseed.always.throws.uoe)
      throw new UnsupportedOperationException();
    }
  }

  // A @SettableSeed class can extend an unsettable class if it overrides setSeed.
  static class SettableOverridesUnsettable extends Unsettable {
    @SettableSeed
    SettableOverridesUnsettable() {
      super();
    }

    @Override
    public void setSeed(long seed) {}
  }

  // But its override must not call the superclass's setSeed, which might throw.
  static class SettableCallsUnsettableSuper extends Unsettable {
    @SettableSeed
    SettableCallsUnsettableSuper() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (super.setseed)
      super.setSeed(seed);
    }

    void reset(@SettableSeed SettableCallsUnsettableSuper this) {
      // :: error: (super.setseed)
      super.setSeed(42);
    }
  }

  // A class whose @SettableSeed constructors call a @SettableSeed superclass constructor can call
  // super.setSeed.
  static class SettableCallsSettableSuper extends Random {
    @SettableSeed
    SettableCallsSettableSuper() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      super.setSeed(seed + 1);
    }
  }

  // The result of a @PolySettableSeed constructor is @SettableSeed at a call whose argument is
  // @SettableSeed, so the checker examines the class's setSeed.
  static class PolyButThrows extends Random {
    @PolySettableSeed
    PolyButThrows(@PolySettableSeed Random r) {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      throw new UnsupportedOperationException();
    }
  }

  // A @PolySettableSeed constructor whose class's setSeed does not throw is valid.
  static class PolyConstructor extends Random {
    @PolySettableSeed
    PolyConstructor(@PolySettableSeed Random r) {
      super();
    }

    @Override
    public void setSeed(long seed) {
      super.setSeed(seed);
    }
  }

  static class PolyCallsUnsettableSuper extends Unsettable {
    @PolySettableSeed
    PolyCallsUnsettableSuper(@PolySettableSeed Random r) {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (super.setseed)
      super.setSeed(seed);
    }
  }

  void use(@SettableSeed Random settable, Random maybe) {
    new SettableOverridesUnsettable().setSeed(1);
    new SettableCallsSettableSuper().setSeed(1);
    new PolyConstructor(settable).setSeed(1);
    // :: error: (method.invocation)
    new PolyConstructor(maybe).setSeed(1);
  }
}
