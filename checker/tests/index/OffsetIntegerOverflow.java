// Test that an offset that is not an int does not wrap around to an unsound offset.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetIntegerOverflow {

  // Narrowing 4294967296L to an int yields 0.
  void longConstant(int[] a, @LTLengthOf("#1") int i) {
    // :: error: [assignment]
    @LTLengthOf("#1") long j = i + 4294967296L;
  }

  // The offset of the sum is -2 - 2147483647, which wraps around to 2147483647.
  void wrapAround(int[] a, @LTLengthOf(value = "#1", offset = "-2") int i) {
    // :: error: [assignment]
    @LTLengthOf("#1") long j = i + 2147483647L;
  }
}
