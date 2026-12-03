// Test case for Math.min with exactly one operand whose upper-bound type is a literal.  An
// @UpperBoundLiteral type denotes an exact value, but the value of Math.min(8, y) is at most 8, and
// it might differ from 8.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class MathMinLoneLiteral {
  void minThenAndAssign(int[] a, @NonNegative int y) {
    // When y is 5 and a is empty, z is 5, which is not at most a.length.
    // :: error: [assignment]
    @LTLengthOf(value = "#1", offset = "-1") int z = Math.min(8, y) & 7;
  }

  void minWithLength(int[] a, @IndexFor("#1") int y) {
    a[Math.min(8, y)] = 0;
    a[Math.min(y, 8)] = 0;
  }

  void minOfLiterals() {
    int[] arr = new int[4];
    arr[Math.min(3, 8)] = 0;
    // :: error: [array.access.unsafe.high.constant]
    arr[Math.min(4, 8)] = 0;
  }
}
