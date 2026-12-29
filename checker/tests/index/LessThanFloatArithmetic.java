import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.Positive;

// The Less Than Checker must not use algebraic identities to compare floating-point expressions,
// because floating-point arithmetic rounds.
class LessThanFloatArithmetic {

  // If `d` is 1e20, then `d + 1 - d` is 0.
  void cancel(double d, @LessThan("1") int x) {
    // :: error: [assignment]
    @LessThan("d + 1 - d") int y = x;
  }

  void cancelInSource(float f, @LessThan("#1 + 1 - #1") int x) {
    // :: error: [assignment]
    @LessThan("1") int y = x;
  }

  // The operands of `n + d - n` are converted to double.
  void cancelInteger(long n, double d, @LessThan("#2") int x) {
    // :: error: [assignment]
    @LessThan("n + d - n") int y = x;
  }

  void cancelNegated(double d, @LessThan("1") int x) {
    // :: error: [assignment]
    @LessThan("-(d - 1 - d)") int y = x;
  }

  // If `d` is 1e20, then `d + 1 - d` is 0.
  void cancelConstant(double d) {
    // :: error: [assignment]
    @LessThan("d + 1 - d") int y = 0;
  }

  // Floating-point addition is not associative.
  void reassociate(double d, @LessThan("#1 + 1 + 1") int x) {
    // :: error: [assignment]
    @LessThan("d + 2") int y = x;
  }

  void sameText(double d, @LessThan("#1 + 1 - #1") int x, @LessThan("-(#1 + 1)") int y) {
    @LessThan("d + 1 - d") int x1 = x;
    @LessThan("-(d + 1)") int y1 = y;
  }

  void comparison(double d, int i) {
    if (i < d + 1) {
      @LessThan("d + 1") int j = i;
    }
  }

  // If `d` is 1e20 and `x` is 0, then `d + 1 - d - x` is 0.
  void subtract(double d, @LessThan("1") int x) {
    // :: error: [assignment]
    @Positive int y = (int) ((d + 1 - d) - x);
  }

  void integerCancel(int n, @LessThan("1") int x) {
    @LessThan("n + 1 - n") int y = x;
  }
}
