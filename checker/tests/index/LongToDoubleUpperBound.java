import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.PolyUpperBound;

// Converting a `long` to `double` might round it, but not in a way that invalidates a bound whose
// offset is an integer:  a `long` that is less than an array length is less than 2^31, so it
// converts exactly, unless it is so negative that the rounded value is still negative.
//
// The Upper Bound Checker does not permit annotations on floating-point types.  So these tests
// observe the bound of a floating-point value through a cast to `int`.
public class LongToDoubleUpperBound {

  void zeroOffset(int[] a, @LTLengthOf("#1") long n) {
    double d = n;
    @LTLengthOf("a") int copy = (int) d;
  }

  void integerOffset(int[] a, @LTLengthOf(value = "#1", offset = "1") long n) {
    double d = n;
    @LTLengthOf(value = "a", offset = "1") int copy = (int) d;
  }

  // `k` might be a large negative `long`, so that `n` is large and rounding to `double` increases
  // it.
  void expressionOffset(int[] a, long k, @LTLengthOf(value = "#1", offset = "#2") long n) {
    double d = n;
    // :: error: (assignment)
    @LTLengthOf(value = "a", offset = "k") int copy = (int) d;
  }

  static @PolyUpperBound long keep(@PolyUpperBound long x, int[] ignored) {
    return x;
  }

  // The type of the call is the type of `n`, which is about the array that `a` referred to before
  // the second argument reassigns `a`.
  void polymorphicResultOfReassignedSequence(int[] a, @LTLengthOf("#1") long n) {
    double d = keep(n, a = new int[0]);
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
  }

  static @PolyUpperBound Long keepBoxed(@PolyUpperBound Long x, int[] ignored) {
    return x;
  }

  // Like `polymorphicResultOfReassignedSequence`, but the assignment unboxes the result of the
  // call.
  void boxedPolymorphicResultOfReassignedSequence(int[] a, @LTLengthOf("#1") Long n) {
    double d = keepBoxed(n, a = new int[0]);
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
  }

  // The right-hand side might change `p`, so after the assignment `p.value` might be a field of a
  // different object, which the assignment did not write.
  static class Holder {
    double value;
  }

  void relocatedTarget(int[] a, @LTLengthOf("#1") long n, Holder p, Holder q) {
    p.value = ((p = q) == q ? n : n);
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) p.value;
  }

  // Boxing does not change the rounded value.
  void boxedExpressionOffset(int[] a, long k, @LTLengthOf(value = "#1", offset = "#2") long n) {
    Double boxed = (double) n;
    // :: error: (assignment)
    @LTLengthOf(value = "a", offset = "k") int copy = (int) (double) boxed;
  }
}
