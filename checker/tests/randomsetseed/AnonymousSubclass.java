import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

public class AnonymousSubclass {

  // The constructor of an anonymous class has no annotation, so its result is
  // @MaybeSettableSeed.
  void noOverride() {
    Random r = new Random() {};
    // :: error: (method.invocation)
    r.setSeed(1);
  }

  void throwingOverride() {
    Random r =
        new Random() {
          @Override
          public void setSeed(long seed) {
            // :: error: (setseed.always.throws.uoe)
            throw new UnsupportedOperationException();
          }
        };
    // :: error: (method.invocation)
    r.setSeed(1);
  }

  void annotatedNoOverride() {
    Random r = new @SettableSeed Random() {};
    r.setSeed(1);
  }

  void annotatedThrowingOverride() {
    Random r =
        new @SettableSeed Random() {
          @Override
          public void setSeed(long seed) {
            // :: error: (setseed.throws.uoe)
            throw new UnsupportedOperationException();
          }
        };
    r.setSeed(1);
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

  // The constructor of Unsettable is not @SettableSeed, so the framework warns about the annotation
  // on the `new` expression.
  void annotatedSubclassOfUnsettable() {
    // :: warning: (cast.unsafe.constructor.invocation)
    Random r = new @SettableSeed Unsettable() {};
    r.setSeed(1);
  }
}
