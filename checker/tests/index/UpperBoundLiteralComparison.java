// Test case for refinement of a value whose upper-bound type is an exact literal, and refinement by
// a value whose upper-bound type is an exact literal.  The refined type must not be bottom, which
// would make any array access with the value type-check.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.PolyUpperBound;
import org.checkerframework.checker.index.qual.Positive;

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

  void indexEqualsLiteralLengthUnknown(int[] a, @IndexFor("#1") int x, int[] b) {
    if (x == 8) {
      // x is 8, but b might have length 0.
      // :: error: [assignment]
      @LTLengthOf("b") int z = x;
    }
  }

  void literalArrayDimension() {
    int n = 3;
    int[] arr = new int[n];
    int[] b = new int[1];
    // :: error: [array.access.unsafe.high.constant]
    b[n] = 0;
  }

  void polyEqualsLiteral(@NonNegative @PolyUpperBound int p, int[] c) {
    int three = 3;
    if (p == three) {
      // :: error: [array.access.unsafe.high.constant]
      c[p] = 0;
    }
  }

  @PolyUpperBound int returnLiteralEqualToPoly(@PolyUpperBound int p) {
    int three = 3;
    if (p == three) {
      return three;
    }
    return p;
  }

  void nestedMathMinWithPoly(
      int[] a, int[] b, @IndexFor("#1") int i, @NonNegative @PolyUpperBound int p) {
    int m = Math.min(i, Math.min(3, p));
    int n = Math.min(Math.min(3, p), i);
    a[m] = 0;
    a[n] = 0;
    // :: error: [array.access.unsafe.high]
    b[m] = 0;
    // :: error: [array.access.unsafe.high]
    b[n] = 0;
  }

  void polyGreaterOrEqualLiteral(@NonNegative @PolyUpperBound int p, int[] c) {
    int three = 3;
    if (p >= three) {
      // :: error: [array.access.unsafe.high.constant]
      c[three] = 0;
    }
  }

  // A caller might instantiate @PolyUpperBound with a literal, as in `polyGreaterOrEqualInt(1, 0)`,
  // which would return 0 as a value of type @UpperBoundLiteral(1).
  @PolyUpperBound int polyGreaterOrEqualInt(@PolyUpperBound int p, int i) {
    if (p >= i) {
      // :: error: [return]
      return i;
    }
    return p;
  }

  @PolyUpperBound int polyGreaterOrEqualAssignment(@PolyUpperBound int p, int i) {
    int copy;
    if (p >= (copy = i)) {
      // :: error: [return]
      return copy;
    }
    return p;
  }

  void literalRemainderLength(int[] a, int[] b) {
    // :: error: [array.access.unsafe.high]
    b[5 % a.length] = 0;
    a[5 % a.length] = 0;
  }

  void lengthEqualsLiteral(int[] a, int[] b) {
    if (a.length == 3) {
      // :: error: [array.access.unsafe.high.constant]
      b[a.length] = 0;
    }
  }

  void literalLessThanBound(int[] a, int x) {
    int i = 3;
    if (i < x) {
      if (x < a.length) {
        int[] c = new int[2];
        // :: error: [array.access.unsafe.high.constant]
        c[i] = 0;
        a[i] = 0;
      }
    }
  }
}
