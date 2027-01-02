import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class SetSeedOnThis {

  static List<@SettableSeed Random> registry = new ArrayList<>();

  // In a constructor of a final class, `this` has the type of the constructor's result.
  static final class FinalSettable extends Random {
    @SettableSeed
    FinalSettable() {
      super();
      setSeed(1);
      this.setSeed(2);
      registry.add(this);
    }

    FinalSettable(long seed) {
      super(seed);
      // :: error: (method.invocation)
      setSeed(1);
    }

    void reset() {
      // :: error: (method.invocation)
      setSeed(42);
    }

    void resetSettable(@SettableSeed FinalSettable this) {
      setSeed(42);
    }
  }

  // In a constructor or initializer of a class that is not final, `this` is @MaybeSettableSeed,
  // because `this` can be an instance of a subclass whose setSeed throws.
  static class NonFinalSettable extends Random {
    {
      // :: error: (method.invocation)
      setSeed(0);
    }

    @SettableSeed
    NonFinalSettable() {
      super();
      // :: error: (method.invocation)
      setSeed(1);
      // :: error: (method.invocation)
      this.setSeed(2);
      // :: error: (argument)
      registry.add(this);
      Runnable r =
          () -> {
            // :: error: (method.invocation)
            setSeed(3);
          };
    }

    void resetSettable(@SettableSeed NonFinalSettable this) {
      setSeed(42);
      registry.add(this);
    }
  }

  // A subclass of NonFinalSettable whose setSeed throws once construction is complete.
  static class Throwing extends NonFinalSettable {
    private boolean ready = true;

    Throwing() {
      super();
    }

    @Override
    public void setSeed(long seed) {
      if (ready) {
        throw new UnsupportedOperationException();
      }
    }
  }

  // If a class declaration is @SettableSeed, then each subclass must be declared @SettableSeed
  // too, and the checker examines its setSeed.  So `this` is @SettableSeed in a constructor or
  // initializer of the class.
  @SettableSeed
  static class DeclaredSettable extends Random {
    {
      setSeed(0);
    }

    DeclaredSettable() {
      super();
      setSeed(1);
      registry.add(this);
    }
  }

  // :: error: (declaration.inconsistent.with.extends.clause)
  static class UndeclaredSubclass extends DeclaredSettable {}

  @SettableSeed
  static class ThrowingSubclass extends DeclaredSettable {
    @Override
    public void setSeed(long seed) {
      // :: error: (setseed.throws.uoe)
      throw new UnsupportedOperationException();
    }
  }

  void anonymousSubclassOfDeclaredSettable() {
    Random r =
        new DeclaredSettable() {
          @Override
          public void setSeed(long seed) {
            // :: error: (setseed.throws.uoe)
            throw new UnsupportedOperationException();
          }
        };
  }

  // In an anonymous class, `this` cannot be an instance of a subclass.
  void anonymous() {
    Random r =
        new @SettableSeed Random() {
          {
            setSeed(1);
          }
        };
  }
}
