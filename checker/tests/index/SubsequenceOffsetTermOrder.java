// The Upper Bound Checker must recognize the negation of the `from` element of `@HasSubsequence`
// regardless of the order in which an offset's terms are written.

import org.checkerframework.checker.index.qual.HasSubsequence;
import org.checkerframework.checker.index.qual.LTLengthOf;

public class SubsequenceOffsetTermOrder {
  // The checker cannot prove that a sum is effectively final.
  @SuppressWarnings("not.final") // Each field in the sum is final.
  @HasSubsequence(subsequence = "this", from = "this.s - this.c - this.b", to = "this.end")
  int[] array;

  final int s;
  final int b;
  final int c;
  final int end;

  SubsequenceOffsetTermOrder(int s, int b, int c, int end) {
    this.s = s;
    this.b = b;
    this.c = c;
    this.end = end;
  }

  void sameOrder(@LTLengthOf(value = "this", offset = "-this.s + this.c + this.b") int x) {
    @LTLengthOf("array") int y = x;
  }

  void differentOrder(@LTLengthOf(value = "this", offset = "this.b - this.s + this.c") int x) {
    @LTLengthOf("array") int y = x;
  }

  // The offset contains `this.b` twice and does not contain `this.c`.
  void differentTerms(@LTLengthOf(value = "this", offset = "-this.s + this.b + this.b") int x) {
    // :: error: [assignment]
    @LTLengthOf("array") int y = x;
  }
}
