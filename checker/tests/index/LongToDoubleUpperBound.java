import org.checkerframework.checker.index.qual.LTLengthOf;

// Converting a `long` to `double` might round it, but not in a way that invalidates a bound whose
// offset is an integer:  a `long` that is less than an array length is less than 2^31, so it
// converts exactly, unless it is so negative that the rounded value is still negative.
public class LongToDoubleUpperBound {

  void zeroOffset(int[] a, @LTLengthOf("#1") long n) {
    double d = n;
    @LTLengthOf("a") double copy = d;
  }

  void integerOffset(int[] a, @LTLengthOf(value = "#1", offset = "1") long n) {
    double d = n;
    @LTLengthOf(value = "a", offset = "1") double copy = d;
  }

  // `k` might be a large negative `long`, so that `n` is large and rounding to `double` increases
  // it.
  void expressionOffset(int[] a, long k, @LTLengthOf(value = "#1", offset = "#2") long n) {
    double d = n;
    // :: error: (assignment)
    @LTLengthOf(value = "a", offset = "k") double copy = d;
  }

  // Boxing does not change the rounded value.
  void boxedExpressionOffset(int[] a, long k, @LTLengthOf(value = "#1", offset = "#2") long n) {
    Double boxed = (double) n;
    // :: error: (assignment)
    @LTLengthOf(value = "a", offset = "k") Double copy = boxed;
  }
}
