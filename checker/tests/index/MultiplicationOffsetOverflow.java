// Test that refining the operands of a multiplication does not crash when adding 1 to the offset
// of the bound overflows.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.Positive;

public class MultiplicationOffsetOverflow {

  void maxOffset(
      int[] a, @LTLengthOf(value = "#1", offset = "2147483646") int limit, @Positive int i) {
    // In the then branch, i * 2 is @LTLengthOf(value = "a", offset = "2147483647"), and adding 1
    // to that offset to refine i overflows.
    if (i * 2 < limit) {}
  }

  void smallOffset(int[] a, @LTLengthOf(value = "#1", offset = "-1") int limit, @Positive int i) {
    if (i * 2 < limit) {
      @LTLengthOf("a") int j = i;
    }
  }
}
