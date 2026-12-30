// The Upper Bound Checker must not use algebraic identities to simplify floating-point offsets,
// because floating-point arithmetic rounds.  For example, if `d` is 1e20, then `d + (1 - d)` is 0.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetFloatingPoint {

  // :: error: [expression.unparsable]
  void nested(int[] a, double d, @LTLengthOf(value = "#1", offset = "#2 + (1 - #2)") int i) {
    // :: error: [assignment]
    @LTLengthOf(value = "a", offset = "1") int k = i;
  }

  // :: error: [expression.unparsable]
  void flat(int[] a, float f, @LTLengthOf(value = "#1", offset = "#2 + 1 - #2") int i) {
    // :: error: [assignment]
    @LTLengthOf(value = "a", offset = "1") int k = i;
  }

  void subtract(int[] a, double d, @LTLengthOf("#1") int i) {
    int j = (int) (i - (d + (1 - d)));
    // :: error: [assignment]
    @LTLengthOf(value = "a", offset = "1") int k = j;
  }

  void compareSum(int[] a, double d, @LTLengthOf("#1") int i, int j) {
    if (j + (d + (1 - d)) <= i) {
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "1") int k = j;
    }
  }

  void compareDifference(int[] a, double d, @LTLengthOf("#1") int i, int j) {
    if (i - j >= d + (1 - d)) {
      // :: error: [assignment]
      @LTLengthOf(value = "a", offset = "1") int k = j;
    }
  }

  void integral(int[] a, long n, @LTLengthOf(value = "#1", offset = "#2 + (1 - #2)") int i) {
    @LTLengthOf(value = "a", offset = "1") int k = i;
  }
}
