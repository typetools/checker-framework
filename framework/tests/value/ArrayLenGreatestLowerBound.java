import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// The greatest lower bound of two incomparable array-length annotations permits the lengths that
// both annotations permit.  It is not bottom, which would make the code that uses it unreachable.
public class ArrayLenGreatestLowerBound {

  // The comparison refines the length of `a` to [6, 40], which has more values than an @ArrayLen
  // holds, so the GLB is of an @ArrayLen and an @ArrayLenRange(from = 6, to = 40).
  void listAndRange(int @ArrayLen({5, 7, 50}) [] a, @IntRange(from = 6, to = 40) int n) {
    if (a.length == n) {
      int @ArrayLen(7) [] b = a;
      // :: error: (assignment)
      int @ArrayLen(50) [] c = a;
    }
  }

  void listAndList(int @ArrayLen({5, 7}) [] a, @IntVal({7, 9}) int n) {
    if (a.length == n) {
      int @ArrayLen(7) [] b = a;
      // :: error: (assignment)
      int @ArrayLen(5) [] c = a;
    }
  }

  void rangeAndRange(
      int @ArrayLenRange(from = 0, to = 20) [] a, @IntRange(from = 10, to = 30) int n) {
    if (a.length == n) {
      int @ArrayLenRange(from = 10, to = 20) [] b = a;
      // :: error: (assignment)
      int @ArrayLenRange(from = 15, to = 20) [] c = a;
    }
  }
}
