import java.util.List;
import java.util.Random;
import org.checkerframework.checker.randomsetseed.qual.PolySettableSeed;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;

// In a polymorphic constructor of an extensible class, `this` is @MaybeSettableSeed. Otherwise, an
// unannotated subclass whose setSeed throws could pass a List<@SettableSeed Random> to super() and
// so store itself in that list.
public class PolyConstructorThis {

  static class Poly extends Random {
    @PolySettableSeed
    Poly(@PolySettableSeed Random r, List<@PolySettableSeed Random> out) {
      super();
      // :: error: (argument)
      out.add(this);
    }
  }

  static class Throws extends Poly {
    Throws(List<@SettableSeed Random> out) {
      super(new Random(), out);
    }

    @Override
    public void setSeed(long seed) {
      if (seed < 0) {
        throw new UnsupportedOperationException();
      }
      super.setSeed(seed);
    }
  }

  // In a final class, `this` keeps its @PolySettableSeed type.
  static final class FinalPoly extends Random {
    @PolySettableSeed
    FinalPoly(@PolySettableSeed Random r, List<@PolySettableSeed Random> out) {
      super();
      out.add(this);
    }
  }
}
