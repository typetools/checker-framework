// The Upper Bound Checker must not crash if the sum of the integer literals in an offset is outside
// the range of `int`.  It reports an error where the offset is written, and it treats the offset as
// giving no information.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class OffsetOutOfRange {

  static final int MAX = 2147483647;

  // :: error: [expression.unparsable]
  void assign(int[] a, long n, @LTLengthOf(value = "#1", offset = "#2 + 2147483647 + 1") int i) {
    // :: error: [assignment]
    @LTLengthOf("a") int j = i;
  }

  int access(
      int[] a,
      long n,
      // :: error: [expression.unparsable]
      @NonNegative @LTLengthOf(value = "#1", offset = "#2 + 2147483647 + 1") int i) {
    // :: error: [array.access.unsafe.high]
    return a[i];
  }

  @LTLengthOf(value = "#1", offset = "#2 + 2147483647 + 1")
  // :: error: [expression.unparsable]
  static int returned(int[] a, int n) {
    return 5;
  }

  @LTLengthOf(value = "#1", offset = "#2 + MAX + 1")
  // :: error: [expression.unparsable]
  static int returnedConstant(int[] a, int n) {
    return 5;
  }

  void local(int[] a, int n) {
    // :: error: [expression.unparsable]
    @LTLengthOf(value = "a", offset = "n + 2147483647 + 1") int i = 5;
  }

  @LTLengthOf(value = "#1", offset = "#2 + 2147483646 + 1")
  static int inRange(int[] a, int n) {
    // :: error: [return]
    return 5;
  }
}
