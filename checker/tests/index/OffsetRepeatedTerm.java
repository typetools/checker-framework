// The Upper Bound Checker must not ignore how many times a term occurs in an offset.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetRepeatedTerm {
  void repeatedTerm(
      int[] a, int x, int y, @LTLengthOf(value = "#1", offset = "#2 + #2 + #3") int i) {
    @LTLengthOf(value = "a", offset = "y + x + x") int k = i;
    @LTLengthOf(value = "a", offset = "x + y + y")
    // :: error: [assignment]
    int k2 = i;
  }
}
