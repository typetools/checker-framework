import org.checkerframework.common.value.qual.IntRange;

// A cast from an integral type to float or double rounds a value whose magnitude exceeds 2^24 or
// 2^53, so the range of the result can differ from the range of the operand.
public class FloatCastRounding {

  void longToFloat(@IntRange(from = 16777217, to = 16777300) long l) {
    // (float) 16777217L is 16777216f.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) l;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) l;
  }

  void intToFloat(@IntRange(from = 2147483000, to = Integer.MAX_VALUE) int i) {
    // (float) 2147483000 is 2147482880f, and (float) Integer.MAX_VALUE is 2147483648f.
    // :: error: (assignment)
    @IntRange(from = 2147483000, to = Integer.MAX_VALUE) float f1 = (float) i;
    @IntRange(from = 2147482880, to = 2147483648L) float f2 = (float) i;
  }

  void longToDouble(@IntRange(from = 9007199254740993L, to = 9007199254741100L) long l) {
    // (double) 9007199254740993L is 9007199254740992d.
    // :: error: (assignment)
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d1 = (double) l;
    @IntRange(from = 9007199254740992L, to = 9007199254741100L) double d2 = (double) l;
  }

  void largeLongToFloat(@IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    // (float) Long.MAX_VALUE is 2^63, which the checker represents by Long.MAX_VALUE.
    @IntRange(from = 0, to = Long.MAX_VALUE) float f = (float) l;
    @IntRange(from = 0, to = Long.MAX_VALUE) double d = (double) l;
    // Converting 2^63 to long yields Long.MAX_VALUE.
    @IntRange(from = 0, to = Long.MAX_VALUE) long l2 = (long) (double) l;
    // :: error: (assignment)
    @IntRange(from = 1, to = Long.MAX_VALUE) float f2 = (float) l;
  }

  void smallValues(@IntRange(from = -16777216, to = 16777216) long l) {
    // Every value in the range is exactly representable as a float.
    @IntRange(from = -16777216, to = 16777216) float f = (float) l;
    @IntRange(from = -16777216, to = 16777216) double d = (double) l;
  }

  void doubleToFloat(@IntRange(from = 16777217, to = 16777300) double d) {
    // (float) 16777217d is 16777216f.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) d;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) d;
  }

  // These casts change no value.
  void exactCasts(
      @IntRange(from = 16777217, to = 16777300) float f,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d) {
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) f;
    @IntRange(from = 16777217, to = 16777300) double d1 = (double) f;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d2 = (double) d;
  }

  // These casts unbox a Float or a Double, so they change no value.
  <F extends Float, D extends Double> void exactTypeVariableCasts(
      @IntRange(from = 16777217, to = 16777300) F f,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) D d) {
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) f;
    @IntRange(from = 16777217, to = 16777300) double d1 = (double) f;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d2 = (double) d;
  }

  // Each of these casts succeeds only if its operand is a Float or a Double, respectively, so it
  // changes no value.
  void exactReferenceCasts(
      @IntRange(from = 16777217, to = 16777300) Object o,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) Number n) {
    @IntRange(from = 16777217, to = 16777300) float f = (float) o;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d = (double) n;
  }

  // These casts unbox to an integral type and then round.
  <I extends Integer, L extends Long> void integralTypeVariableCasts(
      @IntRange(from = 16777217, to = 16777300) I i,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) L l) {
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) i;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) i;
    // :: error: (assignment)
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d1 = (double) l;
    @IntRange(from = 9007199254740992L, to = 9007199254741100L) double d2 = (double) l;
  }

  // A comparison of an integral value to a floating-point value rounds the integral value.

  void equalToOwnCast(@IntRange(from = 16777201, to = 16777217) long l) {
    float f = (float) l;
    if (l == f) {
      // l might be 16777217, because (float) 16777217L is 16777216f.
      // :: error: (assignment)
      @IntRange(from = 16777201, to = 16777216) long x = l;
      @IntRange(from = 16777201, to = 16777217) long y = l;
    }
    if (l != f) {
    } else {
      // :: error: (assignment)
      @IntRange(from = 16777201, to = 16777216) long x = l;
    }
  }

  void atMostOwnCast(@IntRange(from = 16777201, to = 16777217) long l) {
    float f = (float) l;
    if (l <= f) {
      // :: error: (assignment)
      @IntRange(from = 16777201, to = 16777216) long x = l;
    }
    if (f >= l) {
      // :: error: (assignment)
      @IntRange(from = 16777201, to = 16777216) long x = l;
    }
    if (l > f) {
    } else {
      // :: error: (assignment)
      @IntRange(from = 16777201, to = 16777216) long x = l;
    }
  }

  void atLeastOwnCast(@IntRange(from = -16777217, to = -16777201) long l) {
    float f = (float) l;
    if (l >= f) {
      // l might be -16777217, because (float) -16777217L is -16777216f.
      // :: error: (assignment)
      @IntRange(from = -16777216, to = -16777201) long x = l;
    }
  }

  void equalToOwnDoubleCast(@IntRange(from = 9007199254740977L, to = 9007199254740993L) long l) {
    double d = (double) l;
    if (l == d) {
      // l might be 9007199254740993, because (double) 9007199254740993L is 9007199254740992d.
      // :: error: (assignment)
      @IntRange(from = 9007199254740977L, to = 9007199254740992L) long x = l;
    }
  }

  // The cast converts every value of l to 4611686018427387904f, so the condition is always true.
  void alwaysEqualToOwnCast(
      @IntRange(from = 4611686018427387905L, to = 4611686018427388000L) long l) {
    float f = (float) l;
    if (l == f) {
      // :: error: (assignment)
      @IntRange(from = 3, to = 3) long x = l;
    }
  }

  // f might be 16777216, because (float) 16777217L is 16777216f.
  void refineFloatByLong(
      @IntRange(from = 16777217, to = 16777300) long l,
      @IntRange(from = 0, to = 16777216) float f) {
    if (f == l) {
      // :: error: (assignment)
      @IntRange(from = 0, to = 1) float g = f;
    }
    if (f >= l) {
      // :: error: (assignment)
      @IntRange(from = 0, to = 1) float g = f;
    }
  }

  // The condition is true if i is 1000000001, because (float) 1000000001 is 1e9f.
  void atMostConstant(@IntRange(from = 0) int i) {
    if (i <= 1e9f) {
      // :: error: (assignment)
      @IntRange(from = 0, to = 1000000000) int x = i;
    }
  }

  // Rounding does not make a strict comparison true, so it does not affect these refinements.
  void strictComparison(@IntRange(from = 0) int i) {
    if (i < 1e9f) {
      @IntRange(from = 0, to = 999999999) int x = i;
    } else if (i > 1e9f) {
      @IntRange(from = 1000000001) int x = i;
    }
  }

  // Every value of small magnitude is exactly representable, so the refinement is exact.
  void smallConstant(@IntRange(from = 0) int i) {
    if (i <= 10f) {
      @IntRange(from = 0, to = 10) int x = i;
    }
    if (i >= 10f) {
      @IntRange(from = 10) int x = i;
    }
    if (i == 10f) {
      @IntRange(from = 10, to = 10) int x = i;
    }
  }

  // The remaining methods contain no cast, so no range is rounded.

  void copy(@IntRange(from = 0) double d) {
    double e = d;
    @IntRange(from = 0) double g = e;
  }

  void refineFloat(@IntRange(from = 0, to = 100000000) float f) {
    if (f > 16777216) {
      @IntRange(from = 16777217, to = 100000000) float g = f;
    }
  }

  // Every value of i is converted to 1e9f.
  void equalToConstant(@IntRange(from = 1000000000, to = 1000000020) int i) {
    if (i == 1e9f) {}
    if (i != 1e9f) {}
  }

  void refineDouble(@IntRange(from = 0) long l, @IntRange(from = -100, to = 100) double d) {
    if (d >= l) {
      @IntRange(from = 0, to = 100) double e = d;
    }
  }

  void refineArrayElement(@IntRange(from = 5) int[] a, @IntRange(from = 0) long[] b) {
    if (a[0] > 10f) {
      @IntRange(from = 11) int x = a[0];
    }
    if (b[0] < 10.0) {
      @IntRange(from = 0, to = 9) long y = b[0];
    }
  }
}
