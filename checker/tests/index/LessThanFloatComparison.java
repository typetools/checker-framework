import org.checkerframework.checker.index.qual.LessThan;

// A comparison that is performed in floating point does not imply an integral bound, because
// converting an integral operand to a floating-point type might round it.
class LessThanFloatComparison {

  // If `limit` is 16777216 and `i` is 16777217, then both round to 16777216.0f, so
  // `limit >= (f = i)` is true, but `i < limit + 1` is false.
  void rounding(int limit, int i) {
    float f;
    if (limit >= (f = i)) {
      // :: error: [assignment]
      @LessThan("limit + 1") int j = i;
    }
  }

  void roundingExample() {
    rounding(16777216, 16777217);
  }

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

  void intComparison(int limit, int i) {
    if (limit >= i) {
      @LessThan("limit + 1") int j = i;
    }
  }
}
