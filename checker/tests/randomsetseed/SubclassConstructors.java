import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class SubclassConstructors {

  // An unannotated constructor has a @MaybeSettableSeed result.
  static class Unannotated extends Random {
    Unannotated() {
      super();
    }
  }

  static class Settable extends Random {
    @SettableSeed
    Settable() {
      super();
    }

    @SettableSeed
    Settable(long seed) {
      super(seed);
    }
  }

  // A class with no explicit constructor has a constructor that javac generates, which has no
  // annotation.
  static class NoExplicitConstructor extends Random {}

  // A class can have both a @SettableSeed constructor and an unannotated one.
  static class Mixed extends Random {
    @SettableSeed
    Mixed() {
      super();
    }

    Mixed(long seed) {
      super(seed);
    }

    @Override
    public void setSeed(long seed) {
      if (seed < 0) {
        // :: error: (setseed.throws.uoe)
        throw new UnsupportedOperationException();
      }
      super.setSeed(seed);
    }
  }

  // A @SettableSeed constructor must not call a constructor that is not @SettableSeed, unless the
  // class overrides setSeed.
  static class SettableOverUnannotated extends Unannotated {
    @SettableSeed
    SettableOverUnannotated() {
      // :: error: (super.invocation)
      super();
    }
  }

  static class SettableThisCall extends Random {
    SettableThisCall(int unused) {
      super();
    }

    @SettableSeed
    SettableThisCall() {
      // :: error: (this.invocation)
      this(0);
    }
  }

  void use() {
    // :: error: (method.invocation)
    new Unannotated().setSeed(1);
    new Settable().setSeed(1);
    new Settable(42).setSeed(1);
    // :: error: (method.invocation)
    new NoExplicitConstructor().setSeed(1);
    new Mixed().setSeed(1);
    // :: error: (method.invocation)
    new Mixed(42).setSeed(1);
  }
}
