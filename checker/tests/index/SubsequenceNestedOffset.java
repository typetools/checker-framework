// The Upper Bound Checker must correctly negate the `from` element of `@HasSubsequence` when `from`
// contains a parenthesized sum.  The negation of `s - (b + 1)` is `-s + (b + 1)`, not
// `-s + (b - 1)`.

import org.checkerframework.checker.index.qual.HasSubsequence;
import org.checkerframework.checker.index.qual.LTLengthOf;

public class SubsequenceNestedOffset {
  // The checker cannot prove that a sum is effectively final.
  @SuppressWarnings("not.final") // Each field in the sum is final.
  @HasSubsequence(subsequence = "this", from = "this.s - (this.b + 1)", to = "this.end")
  int[] array;

  final int s;
  final int b;
  final int end;

  SubsequenceNestedOffset(int s, int b, int end) {
    this.s = s;
    this.b = b;
    this.end = end;
  }

  void correctNegation(@LTLengthOf(value = "this", offset = "-this.s + (this.b + 1)") int x) {
    @LTLengthOf("array") int y = x;
  }

  void incorrectNegation(@LTLengthOf(value = "this", offset = "-this.s + (this.b - 1)") int x) {
    // :: error: [assignment]
    @LTLengthOf("array") int y = x;
  }
}
