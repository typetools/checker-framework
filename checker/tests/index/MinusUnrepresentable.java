// The Lower Bound Checker must not use a fact about part of the left operand of a subtraction when
// it cannot represent the whole left operand, such as a conditional expression.

import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.Positive;

public class MinusUnrepresentable {
  void conditional(boolean c, int x, int y, @LessThan("0") int small) {
    // :: error: [assignment]
    @Positive int p = (c ? x : y) - small;
  }

  void conditionalPlusLiteral(boolean c, int x, int y, @LessThan("5") int small) {
    // :: error: [assignment]
    @Positive int p = ((c ? x : y) + 5) - small;
  }

  void representable(int x, @LessThan("#1 + 5") int small) {
    @Positive int p = (x + 5) - small;
  }
}
