// The Upper Bound Checker must treat a `+` or `-` within parentheses, within a method argument, or
// within a string literal as part of a term of an offset, not as an operator that separates two
// terms.  Otherwise, the offset becomes an expression that cannot be parsed, such as
// `1) + s.length() - (b`, and an assignment to an unrelated field discards the refined type.
//
// The checker must also respect operator precedence and distribute a `-` over a parenthesized sum.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.dataflow.qual.Pure;

public class OffsetParentheses {
  int g;

  @Pure
  static int len(String s) {
    return s.length();
  }

  void subtractedSum(
      int[] a,
      String s,
      int b,
      @LTLengthOf(value = "#1", offset = "#2.length() - (#3 + 1)") int i) {
    int j = i;
    g = 3;
    @LTLengthOf(value = "a", offset = "s.length() - (b + 1)")
    int k = j;
    @LTLengthOf(value = "a", offset = "s.length() - (b + 2)")
    // :: error: [assignment]
    int k2 = j;
  }

  void multipliedSum(
      int[] a,
      String s,
      int b,
      int z,
      @LTLengthOf(value = "#1", offset = "#4 * (#3 + #2.length())") int i) {
    int j = i;
    g = 3;
    @LTLengthOf(value = "a", offset = "z * (b + s.length())")
    int k = j;
  }

  void methodArgument(int[] a, @LTLengthOf(value = "#1", offset = "len(\"a-b\") - 1") int i) {
    @LTLengthOf(value = "a", offset = "len(\"a-b\") - 1")
    int k = i;
    @LTLengthOf(value = "a", offset = "len(\"a - b\") - 1")
    // :: error: [assignment]
    int k2 = i;
  }

  void distributedSubtraction(
      int[] a, int b, int c, @LTLengthOf(value = "#1", offset = "#3 - (#2 + 1)") int i) {
    @LTLengthOf(value = "a", offset = "c - b - 1") int k = i;
    @LTLengthOf(value = "a", offset = "c - b + 1")
    // :: error: [assignment]
    int k2 = i;
  }

  void signedTerm(int[] a, int x, int y, @LTLengthOf(value = "#1", offset = "#2 + -#3") int i) {
    @LTLengthOf(value = "a", offset = "x - y") int k = i;
  }

  // `n & m - 1` means `n & (m - 1)`, not `(n & m) - 1`.
  void bitwiseAnd(int[] a, int n, int m, @LTLengthOf(value = "#1", offset = "#2 & #3 - 1") int i) {
    @LTLengthOf(value = "a", offset = "n & (m - 1)")
    int k = i;
    @LTLengthOf(value = "a", offset = "(n & m - 1) - 1")
    int k2 = i + 1;
    @LTLengthOf(value = "a", offset = "n & m - 2")
    // :: error: [assignment]
    int k3 = i + 1;
  }

  void addBitwiseAnd(int[] a, int n, int m, @LTLengthOf("#1") int i) {
    int j = i + (n & m);
    @LTLengthOf(value = "a", offset = "-(n & m)")
    int k = j;
    @LTLengthOf(value = "a", offset = "-n & m")
    // :: error: [assignment]
    int k2 = j;
  }
}
