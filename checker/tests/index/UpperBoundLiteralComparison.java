// Test case for refinement of a value whose upper-bound type is an exact literal, and refinement by
// a value whose upper-bound type is an exact literal.  The refined type must not be bottom, which
// would make any array access with the value type-check.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.checker.index.qual.UpperBoundLiteral;

public class UpperBoundLiteralComparison {
  void literalLessThanLength(int[] a) {
    int i = 3;
    if (i < a.length) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
      a[i] = 0;
    }
  }

  void literalLessOrEqualLength(int[] a) {
    int i = 3;
    if (i <= a.length - 1) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
      // This access is safe, but this error is a false positive. An upper-bound type cannot
      // express both that i is 3 and that i is less than a.length, so i retains its literal type.
      // Unlike for i < a.length, the Constant Value Checker does not refine the minimum length of
      // a.
      // :: error: [array.access.unsafe.high.constant]
      a[i] = 0;
    }
  }

  void literalPlusLessThanLength(int[] a) {
    int i = 3;
    if (i + 1 < a.length) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
      a[i] = 0;
    }
  }

  void literalMinusLessThanLength(int[] a, int k) {
    int i = 3;
    if (i - k < a.length) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
    }
  }

  void literalTimesLessThanLength(int[] a, @Positive int k) {
    int i = 3;
    if (i * k < a.length) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
    }
  }

  void literalSubtrahend(int[] a) {
    int i = 3;
    if (a.length - i > 0) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
    }
  }

  void indexLessOrEqualLiteral(int[] a, @IndexFor("#1") int y) {
    int five = 5;
    if (y <= five) {
      int[] b = new int[1];
      // :: error: [array.access.unsafe.high]
      b[y] = 0;
      a[y] = 0;
    }
  }

  void unknownLessOrEqualLiteral(int y) {
    int five = 5;
    if (y <= five) {
      // y <= 5 does not imply that y is 5.
      // :: error: [assignment]
      @UpperBoundLiteral(5) int z = y;
    }
  }

  void literalLessOrEqualLiteral() {
    int i = 3;
    int five = 5;
    if (i <= five) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[i] = 0;
    }
  }

  void indexEqualsLiteral(int[] a, @IndexFor("#1") int y) {
    int three = 3;
    if (y == three) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[y] = 0;
      a[y] = 0;
    }
    if (three == y) {
      int[] b = new int[2];
      // :: error: [array.access.unsafe.high.constant]
      b[y] = 0;
      a[y] = 0;
    }
  }

  void literalArrayDimension() {
    int n = 3;
    int[] arr = new int[n];
    int[] b = new int[1];
    // :: error: [array.access.unsafe.high.constant]
    b[n] = 0;
  }
}
