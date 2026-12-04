import java.util.Random;
import org.checkerframework.checker.seed.qual.Seedable;

// User-defined subclasses of Random.
public class SeedSubclass {

  // The constructor result of an unannotated subclass is @MaybeSeedable.
  static class Plain extends Random {
    void reseed() {
      // :: error: [method.invocation]
      setSeed(1);
    }

    void reseedSeedable(@Seedable Plain this) {
      setSeed(1);
    }
  }

  static class Seedy extends Random {
    @Seedable
    Seedy() {}

    @Seedable
    Seedy(long seed) {
      super(seed);
      setSeed(seed + 1);
    }

    // The receiver of an override of setSeed() is @Seedable, even if it is not written.
    @Override
    public void setSeed(long seed) {
      super.setSeed(seed ^ 5);
    }
  }

  static class Throwing extends Random {
    @Seedable
    // :: error: [seedable.setseed.uoe]
    Throwing() {}

    @Override
    public void setSeed(long seed) {
      throw new UnsupportedOperationException();
    }
  }

  // Random's constructors call setSeed(), so a subclass that does not support setSeed() cannot
  // throw unconditionally.  ThreadLocalRandom uses this idiom.
  static class Unseedable extends Random {
    private boolean initialized;

    Unseedable() {
      initialized = true;
    }

    @Override
    public void setSeed(long seed) {
      if (initialized) {
        throw new UnsupportedOperationException();
      }
    }
  }

  static class ClaimsSeedable extends Random {
    private boolean initialized;

    @Seedable
    // :: error: [seedable.setseed.uoe]
    ClaimsSeedable() {
      initialized = true;
    }

    @Override
    public void setSeed(long seed) {
      if (initialized) {
        throw new UnsupportedOperationException();
      }
    }
  }

  static class MyUoe extends UnsupportedOperationException {}

  static class ThrowsSubclassOfUoe extends Random {
    @Seedable
    // :: error: [seedable.setseed.uoe]
    ThrowsSubclassOfUoe() {}

    @Override
    public void setSeed(long seed) {
      throw new MyUoe();
    }
  }

  // A subclass inherits the setSeed() implementation, so it cannot claim more than its superclass.
  static class SubOfUnseedable extends Unseedable {
    @Seedable
    SubOfUnseedable() {
      // :: error: [super.invocation]
      super();
    }
  }

  static class SubOfSeedy extends Seedy {
    @Seedable
    SubOfSeedy() {}
  }

  void uses(Unseedable unseedable, Seedy seedy) {
    new Seedy().setSeed(1);
    new SubOfSeedy().setSeed(1);
    // :: error: [method.invocation]
    new Plain().setSeed(1);
    // The calls below resolve to Unseedable.setSeed() and Seedy.setSeed(), not Random.setSeed().
    // :: error: [method.invocation]
    new Unseedable().setSeed(1);
    // :: error: [method.invocation]
    unseedable.setSeed(1);
    // :: error: [method.invocation]
    seedy.setSeed(1);
  }

  // The checker conservatively treats an instance of an anonymous subclass as @MaybeSeedable.
  void anonymous() {
    Random counting =
        new Random() {
          @Override
          public int nextInt() {
            return 4;
          }
        };
    // :: error: [method.invocation]
    counting.setSeed(1);

    Random throwing =
        new Random() {
          @Override
          public void setSeed(long seed) {
            throw new UnsupportedOperationException();
          }
        };
    // :: error: [method.invocation]
    throwing.setSeed(1);
  }
}
