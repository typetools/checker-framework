// Test that an offset containing an integer literal that is not an int does not crash the checker.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;

public class OffsetLiteralOutOfRange {

  // The negation of -2147483648 is not an int.
  void outOfRange(
      int[] a, int x, @NonNegative @LTLengthOf(value = "#1", offset = "#2 - -2147483648") int i) {
    // :: error: [array.access.unsafe.high]
    int j = a[i];
  }
}
