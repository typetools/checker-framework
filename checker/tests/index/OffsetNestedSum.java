// The Index Checker must negate every term of a parenthesized sum or difference that is added to or
// subtracted from an index.  For example, the offset of `i + (b + 1)` is `-b - 1`, not `-b + 1`.

import org.checkerframework.checker.index.qual.LTLengthOf;

public class OffsetNestedSum {
  void addSum(int[] a, int b, @LTLengthOf("#1") int i) {
    int j = i + (b + 1);
    @LTLengthOf(value = "a", offset = "-b - 1") int k = j;
    @LTLengthOf(value = "a", offset = "-b + 1")
    // :: error: [assignment]
    int k2 = j;
  }

  void addDifference(int[] a, int b, int c, @LTLengthOf("#1") int i) {
    int j = i + (b - c);
    @LTLengthOf(value = "a", offset = "c - b") int k = j;
    @LTLengthOf(value = "a", offset = "-b - c")
    // :: error: [assignment]
    int k2 = j;
  }

  void subtractSum(int[] a, int b, @LTLengthOf("#1") int i) {
    int j = i - (b + 1);
    @LTLengthOf(value = "a", offset = "b + 1") int k = j;
  }

  void addNestedDifference(int[] a, int b, int c, @LTLengthOf("#1") int i) {
    int j = i + (b - (c - 1));
    @LTLengthOf(value = "a", offset = "c - b - 1") int k = j;
    @LTLengthOf(value = "a", offset = "c - b + 1")
    // :: error: [assignment]
    int k2 = j;
  }
}
