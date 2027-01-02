// Tests subtraction whose left operand cannot be represented as an offset equation.

import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

public class SubtractionOffsetError {

  // The sum of the literals is outside the range of int.
  // If n is 2147483649 and x is 1, then the result is -1.
  @Positive long literalSumOutOfRange(long n, @LessThan("#1 - 2147483647") long x) {
    // :: error: [return]
    return n - 2147483647 - 2 - x;
  }

  // The left operand is not expressible as a Java expression.
  // If b is true and x is -1, then the result is -99.
  @Positive int conditionalPositive(boolean b, @LessThan("0") int x) {
    // :: error: [return]
    return (b ? -100 : -200) - x;
  }

  // If b is true and x is 0, then the result is -100.
  @NonNegative int conditionalNonNegative(boolean b, @LessThan("1") int x) {
    // :: error: [return]
    return (b ? -100 : -200) - x;
  }

  @Positive long ok(long n, @LessThan("#1 - 2147483647") long x) {
    return n - 2147483647 - x;
  }
}
