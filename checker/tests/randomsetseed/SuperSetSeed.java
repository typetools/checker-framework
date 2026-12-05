import java.util.Random;
import java.util.function.LongConsumer;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

// Uses of the superclass's setSeed, and overrides of setSeed in classes with no settable
// constructor.
public class SuperSetSeed {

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

  // Each constructor of Random calls setSeed, so an override that throws unconditionally makes
  // each constructor of the class throw.
  static class AlwaysThrows extends Random {
    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.always.throws.uoe)
      throw new UnsupportedOperationException();
    }
  }

  static class AlwaysThrowsAfterStatements extends Random {
    @Override
    public void setSeed(long seed) {
      long unused = seed;
      // :: error: (setseed.always.throws.uoe)
      UnsupportedOperationException e = new UnsupportedOperationException();
      throw e;
    }
  }

  // An override can throw once construction is complete.
  static class ThrowsAfterReturn extends Random {
    private boolean initialized;

    ThrowsAfterReturn() {
      super();
      initialized = true;
    }

    @Override
    public void setSeed(long seed) {
      if (!initialized) {
        return;
      }
      throw new UnsupportedOperationException();
    }
  }

  // A class with no settable constructor, whose constructor calls a @MaybeSettableSeed constructor.
  static class Middle extends Unsettable {
    Middle() {
      super();
    }

    // The override can delegate to the superclass's setSeed:  it runs on a @SettableSeed instance
    // only if a subclass's setSeed calls super.setSeed, which is an error.
    @Override
    public void setSeed(long seed) {
      super.setSeed(seed);
    }

    // But another method cannot.  This method can run on a @SettableSeed instance of a subclass
    // such as SettableBelowMiddle, whose constructor calls Middle().
    void reset(@SettableSeed Middle this) {
      // :: error: (super.setseed)
      super.setSeed(42);
    }

    // A method reference can escape the method that creates it.
    void reference(@SettableSeed Middle this) {
      // :: error: (super.setseed)
      LongConsumer c = super::setSeed;
      c.accept(42);
    }

    // The framework's receiver check reports a use on a receiver that is not @SettableSeed.
    void maybeReceiver() {
      // :: error: (method.invocation)
      super.setSeed(42);
    }
  }

  static class SettableBelowMiddle extends Middle {
    @SettableSeed
    SettableBelowMiddle() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (super.setseed)
      super.setSeed(seed);
    }
  }

  static class SettableReferencesUnsettableSuper extends Unsettable {
    @SettableSeed
    SettableReferencesUnsettableSuper() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      // :: error: (super.setseed)
      LongConsumer c = super::setSeed;
      c.accept(seed);
    }
  }

  // A this() call leads to a constructor whose super() call is @SettableSeed, so the superclass's
  // setSeed does not throw.
  static class SettableThisCallOverrides extends Random {
    SettableThisCallOverrides(int unused) {
      super();
    }

    @SettableSeed
    SettableThisCallOverrides() {
      this(0);
    }

    @Override
    public void setSeed(long seed) {
      super.setSeed(seed);
    }

    void reference(@SettableSeed SettableThisCallOverrides this) {
      LongConsumer c = super::setSeed;
      c.accept(42);
    }
  }

  void use() {
    new SettableBelowMiddle().reset();
    new SettableThisCallOverrides().setSeed(1);
  }
}
