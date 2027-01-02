// The Index Checker must not treat a narrowed sum as the sum of its operands, because a narrowing
// conversion can change the value.  For example, if `b` and `c` are both -100, then `(byte) (b +
// c)` is 56.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetNarrowedSum {
  void addNarrowedSum(int[] a, int b, int c, @LTLengthOf("#1") int i) {
    int j = i + (byte) (b + c);
    @LTLengthOf(value = "a", offset = "-b - c")
    // :: error: [assignment]
    int k = j;
  }

  void addNarrowedOperand(int[] a, int b, int c, @LTLengthOf("#1") int i) {
    int j = i + (b + (byte) c);
    @LTLengthOf(value = "a", offset = "-b - c")
    // :: error: [assignment]
    int k = j;
  }

  void subtractNarrowedSum(int[] a, int b, int c, @LTLengthOf("#1") int i) {
    int j = i - (byte) (b + c);
    @LTLengthOf(value = "a", offset = "b + c")
    // :: error: [assignment]
    int k = j;
  }
}
