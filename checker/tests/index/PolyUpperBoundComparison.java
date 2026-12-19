// Test case for refinement and combination of a @PolyUpperBound value with a value whose type is a
// @LTLengthOf type.  The checker must not crash, and the result must not be bottom, which would
// make any array access with the value type-check.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.PolyUpperBound;

public class PolyUpperBoundComparison {
  void polyEqualsIndex(
      int[] a, @IndexFor("#1") int y, @NonNegative @PolyUpperBound int p, int[] c) {
    if (p == y) {
      a[y] = 0;
      // :: error: [array.access.unsafe.high]
      c[p] = 0;
    }
  }

  void indexEqualsPoly(
      int[] a, @IndexFor("#1") int y, @NonNegative @PolyUpperBound int p, int[] c) {
    if (y == p) {
      a[y] = 0;
      // :: error: [array.access.unsafe.high]
      c[p] = 0;
    }
  }

  void polyLessThanIndex(
      int[] a, @IndexFor("#1") int y, @NonNegative @PolyUpperBound int p, int[] c) {
    if (p < y) {
      // :: error: [array.access.unsafe.high]
      c[p] = 0;
    }
  }

  void lessThanIndexAndPoly(
      int[] a,
      @IndexFor("#1") int y,
      @PolyUpperBound int p,
      @NonNegative @LessThan({"#2", "#3"}) int x,
      int[] c) {
    a[x] = 0;
    // :: error: [array.access.unsafe.high]
    c[x] = 0;
  }

  void lessThanPolyAndIndex(
      int[] a,
      @IndexFor("#1") int y,
      @PolyUpperBound int p,
      @NonNegative @LessThan({"#3", "#2"}) int x,
      int[] c) {
    a[x] = 0;
    // :: error: [array.access.unsafe.high]
    c[x] = 0;
  }

  void mathMinOfIndexAndPoly(
      int[] a, @IndexFor("#1") int i, @NonNegative @PolyUpperBound int p, int[] c) {
    a[Math.min(i, p)] = 0;
    // :: error: [array.access.unsafe.high]
    c[Math.min(i, p)] = 0;
    a[Math.min(p, i)] = 0;
    // :: error: [array.access.unsafe.high]
    c[Math.min(p, i)] = 0;
  }

  void bitwiseAndOfIndexAndPoly(
      int[] a, @IndexFor("#1") int i, @NonNegative @PolyUpperBound int p, int[] c) {
    a[i & p] = 0;
    // :: error: [array.access.unsafe.high]
    c[i & p] = 0;
    a[p & i] = 0;
    // :: error: [array.access.unsafe.high]
    c[p & i] = 0;
  }

  // The negated offset, 2147483648, is not representable as an int.  The checker must not crash.
  void lessThanPolyWithMinIntOffset(
      int[] a, @PolyUpperBound int p, @NonNegative @LessThan("#2 + -2147483648") int x) {
    // :: error: [assignment]
    @LTLengthOf("a") int q = x;
  }

  void conditional(
      boolean b, int[] a, @IndexFor("#2") int y, @NonNegative @PolyUpperBound int p, int[] c) {
    int z = b ? y : p;
    int w = b ? p : y;
    // :: error: [array.access.unsafe.high]
    a[z] = 0;
    // :: error: [array.access.unsafe.high]
    a[w] = 0;
  }

  // Refinement of a @PolyUpperBound value on one branch must not make it @UpperBoundUnknown after
  // the branches merge.
  @PolyUpperBound int refineThenReturn(int[] a, @IndexFor("#1") int y, @NonNegative @PolyUpperBound int p) {
    if (p == y) {
      a[y] = 0;
    }
    int z = p;
    return z;
  }
}
