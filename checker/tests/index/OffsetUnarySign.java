// The Upper Bound Checker must treat a sign at the start of a term of an offset the same way
// regardless of the position of the term.  The string representation of an offset sorts its terms,
// so the representation of `x + -y` must not be `-y + x`, whose first `-` is parsed as a
// subtraction.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetUnarySign {
  void minusSign(int[] a, int x, int y, @LTLengthOf(value = "#1", offset = "#2 + -#3") int i) {
    @LTLengthOf(value = "a", offset = "x + -y")
    int k = i;
    @LTLengthOf(value = "a", offset = "x - y")
    int k2 = i;
    @LTLengthOf(value = "a", offset = "x + y")
    // :: error: [assignment]
    int k3 = i;
  }

  void plusSign(int[] a, int x, int y, @LTLengthOf(value = "#1", offset = "#2 + +#3") int i) {
    @LTLengthOf(value = "a", offset = "x + +y")
    int k = i;
    @LTLengthOf(value = "a", offset = "x + y")
    int k2 = i;
  }

  void signInCode(int[] a, int y, int z, @LTLengthOf("#1") int i) {
    @LTLengthOf(value = "a", offset = "y")
    int k = i + -y;
    @LTLengthOf(value = "a", offset = "y * z")
    int k2 = i + -y * z;
    @LTLengthOf(value = "a", offset = "-y")
    // :: error: [assignment]
    int k3 = i + -y;
  }
}
