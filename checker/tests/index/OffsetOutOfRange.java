// The Upper Bound Checker must not crash if the sum of the integer literals in an offset is outside
// the range of `int`.  It treats such an offset as giving no information.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class OffsetOutOfRange {

  void assign(int[] a, long n, @LTLengthOf(value = "#1", offset = "#2 + 2147483647 + 1") int i) {
    // :: error: [assignment]
    @LTLengthOf("a") int j = i;
  }

  int access(
      int[] a,
      long n,
      @NonNegative @LTLengthOf(value = "#1", offset = "#2 + 2147483647 + 1") int i) {
    // :: error: [array.access.unsafe.high]
    return a[i];
  }
}
