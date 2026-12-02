import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// The greatest lower bound of two incomparable integer annotations permits the values that both
// annotations permit.  It is not bottom, which would make the code that uses it unreachable.
public class IntValGreatestLowerBound {

  // The comparison refines `x` to [6, 9], which is @IntVal({6, 7, 8, 9}), so the GLB is of two
  // @IntVal annotations.
  void listAndList(@IntVal({5, 7, 9}) int x, @IntRange(from = 6, to = 20) int y) {
    if (x == y) {
      @IntVal({7, 9}) int a = x;
      // :: error: (assignment)
      @IntVal(9) int b = x;
    }
  }

  // The comparison refines `x` to [6, 40], which has more values than an @IntVal holds, so the GLB
  // is of an @IntVal and an @IntRange(from = 6, to = 40).
  void listAndRange(@IntVal({5, 7, 50}) int x, @IntRange(from = 6, to = 40) int y) {
    if (x == y) {
      @IntVal(7) int a = x;
      // :: error: (assignment)
      @IntVal(50) int b = x;
    }
  }

  // The comparison refines `x` to [10, 30], so the GLB is of two @IntRange annotations, and it has
  // more values than an @IntVal holds.
  void rangeAndRange(@IntRange(from = 0, to = 20) int x, @IntRange(from = 10, to = 30) int y) {
    if (x == y) {
      @IntRange(from = 10, to = 20) int a = x;
      // :: error: (assignment)
      @IntRange(from = 11, to = 20) int b = x;
    }
  }
}
