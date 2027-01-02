// The Less Than Checker must compare the expressions in `@LessThan` annotations by meaning, not by
// their text.  For example, `n + m` is the same as `m + n`.

import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;

public class LessThanEquivalentExpressions {

  void assign(int n, int m, @LessThan("#1 + #2") int x) {
    @LessThan("m + n") int y = x;
    // :: error: [assignment]
    @LessThan("m - n") int z = x;
  }

  // The sum of the literals in the type of `x` is not an int.
  void literalOverflow(long n, @LessThan("#1 + 2147483647 + 1") int x) {
    // :: error: [assignment]
    @LessThan("n - 2147483647 - 1") int y = x;
  }

  @NonNegative int subtractSignedTerm(int n, int m, @LessThan("#1 + -#2 + 1") int x) {
    return n + -m - x;
  }

  void leastUpperBound(
      boolean b,
      int n,
      int m,
      @LessThan({"#2 + #3", "#2"}) int x,
      @LessThan({"#3 + #2", "#3"}) int y) {
    @LessThan("n + m") int z = b ? x : y;
    // :: error: [assignment]
    @LessThan("n") int z2 = b ? x : y;
  }

  @NonNegative int subtract(int n, int m, @LessThan("#1 + #2") int x) {
    return m + n - x;
  }

  @NonNegative int subtractLessThanOrEqual(int n, int m, @LessThan("1 + #1 + #2") int x) {
    return m + n - x;
  }

  @NonNegative int subtractWrong(int n, int m, @LessThan("#1 + #2 + 2") int x) {
    // :: error: [return]
    return m + n - x;
  }

  void cast(int n, int m, @LessThan("#1 + #2") int x, @LessThan("#1 & #2") int y) {
    @LessThan("n + m") int x1 = (@LessThan("n + m") int) x;
    @LessThan("n + m") int x2 = (@LessThan("m + n") int) x;
    @LessThan("n & m") int y1 = (@LessThan("n & m") int) y;
    // :: warning: [cast.unsafe]
    @LessThan("n") int x3 = (@LessThan("n") int) x;
  }
}
