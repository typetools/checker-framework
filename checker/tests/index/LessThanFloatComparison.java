import org.checkerframework.checker.index.qual.LessThan;

// A non-strict comparison that is performed in floating point does not imply an integral bound,
// because converting an integral operand to a floating-point type might round it.  A strict
// comparison does imply a bound, because rounding is monotonic.
class LessThanFloatComparison {

  // If `limit` is 16777216 and `i` is 16777217, then `f` is 16777216.0f and `f >= i` is true,
  // because `i` rounds to 16777216.0f.  But `i < f + 1` is false.
  void floatRounding(int limit, int i) {
    float f = limit;
    if (f >= i) {
      // :: error: [assignment]
      @LessThan("f + 1") int j = i;
    }
  }

  // If `limit` is 2^53 and `i` is 2^53 + 1, then `d >= i` is true, because `i` rounds to 2^53.
  void doubleRounding(long limit, long i) {
    double d = limit;
    if (d >= i) {
      // :: error: [assignment]
      @LessThan("d + 1") long j = i;
    }
  }

  void floatStrict(float f, int i) {
    if (f > i) {
      @LessThan("f") int j = i;
    }
    if (i < f) {
      @LessThan("f") int j = i;
    }
  }

  void doubleStrict(double d, long i) {
    if (d > i) {
      @LessThan("d") long j = i;
    }
  }

  void intComparison(int limit, int i) {
    if (limit >= i) {
      @LessThan("limit + 1") int j = i;
    }
  }
}
