import org.checkerframework.common.value.qual.DoubleVal;

// Tests an expression of type `float` that is widened to `double`, when converting an integer to
// `float` rounded the value of the expression.  `(float) 16777217` is 16777216f.
public class FloatWidenedToDouble {

  @DoubleVal({0, 16777216}) double conditional(boolean b) {
    float f = 16777217;
    return b ? f : 0.0;
  }

  @DoubleVal({0, 16777216}) double conditionalFalseOperand(boolean b) {
    float f = 16777217;
    return b ? 0.0 : f;
  }

  @DoubleVal({0, 0.5, 16777216}) double nestedConditional(boolean b1, boolean b2) {
    int i = 16777217;
    return b1 ? (b2 ? i : 0.5f) : 0.0;
  }

  // The type of a `float` expression may contain an unrounded value.  Widening the expression to
  // `double` rounds the value.
  float intInFloatConditional(boolean b) {
    int i = 16777217;
    float f = b ? i : 0.5f;
    @DoubleVal({0.5, 16777216}) double d = f;
    return f;
  }

  @DoubleVal({0.5, 16777216}) double switchExpression(int selector) {
    float f = 16777217;
    return switch (selector) {
      case 1 -> f;
      default -> 0.5;
    };
  }

  void assignment() {
    float f = 16777217;
    @DoubleVal(16777216) double d = f;
    // :: error: (assignment)
    @DoubleVal(16777217) double wrong = f;
  }
}
