import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.PolyUpperBound;

// A non-strict or equality floating-point comparison might hold only because it rounds an integral
// operand. If `i` is 16777217 and `a.length` is 16777216, then `(f = i) <= a.length` and
// `(f = i) == a.length` are true, because both operands round to 16777216.0f, but `i` is greater
// than `a.length`.
public class FloatingPointUpperBoundRounding {

  void lessThanOrEqualFloat(int[] a, int i) {
    float f;
    if ((f = i) <= a.length) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void greaterThanOrEqualFloat(int[] a, int i) {
    float f;
    if (a.length >= (f = i)) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void equalFloat(int[] a, int i) {
    float f;
    if ((f = i) == a.length) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void notEqualFloat(int[] a, int i) {
    float f;
    if ((f = i) != a.length) {
    } else {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  // An equality comparison of two `double`s converts neither operand, so it does not round.
  void equalDoubles(int[] a, @LTLengthOf("#1") double limit, double d) {
    if (limit == d) {
      @LTLengthOf("a") double e = d;
    }
  }

  // An equality comparison of two `Double`s compares their identities.
  void equalBoxedDoubles(int[] a, @LTLengthOf("#1") Double limit, Double d) {
    if (limit == d) {
      @LTLengthOf("a") Double e = d;
    }
  }

  // A `double` comparison converts an `int` exactly.
  void greaterThanOrEqualDoubles(int[] a, @LTEqLengthOf("#1") double limit, double d, int i) {
    if (limit >= d) {
      @LTEqLengthOf("a") double e = d;
    }
    double c;
    if (limit >= (c = i)) {
      @LTEqLengthOf("a") double e = c;
      @LTEqLengthOf("a") int j = i;
    }
  }

  // Converting `l` to `double` might round it.  But `d` holds the rounded value, which equals
  // `limit`.
  void equalDoubleAndConvertedLong(int[] a, @LTLengthOf("#1") double limit, long l) {
    double d;
    if (limit == (d = l)) {
      @LTLengthOf("a") double copy = d;
      // :: error: (assignment)
      @LTLengthOf("a") long m = l;
    }
  }

  void equalInt(int[] a, int i) {
    int k;
    if ((k = i) == a.length) {
      @LTEqLengthOf("a") int j = i;
    }
  }

  void lessThanOrEqualInt(int[] a, int i) {
    int k;
    if ((k = i) <= a.length) {
      @LTEqLengthOf("a") int j = i;
    }
  }

  // Copying a `float` does not round it, so the copy keeps its bound.
  void copyFloat(int[] a, @LTLengthOf("#1") float bounded) {
    float copy = bounded;
    @LTLengthOf("a") float use = copy;
  }

  // Converting `n` to `float` might round it up, so `f` does not keep its bound.
  void convertIntToFloat(int[] a, @LTLengthOf("#1") int n) {
    float f = n;
    // :: error: (assignment)
    @LTLengthOf("a") float use = f;
  }

  // Converting `s` to `float` is exact, so `f` keeps its bound.
  void convertShortToFloat(int[] a, @LTLengthOf("#1") short s) {
    float f = s;
    @LTLengthOf("a") float use = f;
  }

  // A strict comparison holds for the unrounded operands too, because rounding is monotonic.
  void lessThanFloat(int[] a, int i) {
    float f;
    if ((f = i) < a.length) {
      @LTLengthOf("a") int j = i;
    }
  }

  // The comparison rounds `a.length` to a `double` in the same way that the assignment rounds `l`.
  void lessThanDoubleFromLong(int[] a, long l) {
    double d;
    if ((d = l) < a.length) {
      @LTLengthOf("a") long j = l;
    }
  }

  // The comparison does not round `a.length` to a `float`.  If `i` and `a.length` are 16777217,
  // then `f` is 16777216.0f, so `(d = (f = i)) < a.length` is true, but `i` is not less than
  // `a.length`.
  void lessThanFloatInDouble(int[] a, int i) {
    float f;
    double d;
    if ((d = (f = i)) < a.length) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  void greaterThanDouble(int[] a, int i) {
    double d;
    if (a.length > (d = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  // The type of `f` is the type of `n`, but rounding makes `f` greater than `n`.  If `n` is
  // 67108870, `a.length` is 67108871, and `i` is 67108871, then `f` is 67108872.0f, so
  // `(f = n) > (d = i)` is true, but `i` is not less than `a.length`.
  void greaterThanRoundedFloat(int[] a, @LTLengthOf("#1") int n, int i) {
    float f;
    double d;
    if ((f = n) > (d = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // The comparison `f > i` implies that `i` is less than `f`, but rounding might make `f` greater
  // than `n`.
  void greaterThanFloatVariableNoAssignment(int[] a, @LTLengthOf("#1") int n, int i) {
    float f = n;
    if (f > i) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  void greaterThanFloatVariable(int[] a, @LTLengthOf("#1") int n, int i) {
    float f = n;
    double d;
    if (f > (d = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // Widening `f` to `double` keeps the value that rounding gave it.
  void greaterThanRoundedFloatInDouble(int[] a, @LTLengthOf("#1") int n, int i) {
    float f;
    double d;
    double e;
    if ((d = (f = n)) > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // Widening `f` to `double` in a separate statement also keeps the value that rounding gave it.
  void greaterThanRoundedFloatInDoubleVariable(int[] a, @LTLengthOf("#1") int n, int i) {
    float f = n;
    double d = f;
    double e;
    if (d > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // Converting `n` to `float` and then to `double` is exact, so `d` has the value and the bound of
  // `n`.
  void greaterThanExactFloatInDoubleVariable(int[] a, @LTLengthOf("#1") short n, int i) {
    float f = n;
    double d = f;
    double e;
    if (d > (e = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  void greaterThanRoundedFloatCastToDouble(int[] a, @LTLengthOf("#1") int n, int i) {
    float f;
    double e;
    if ((double) (f = n) > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // `limit > i` does not imply `limit >= i + 1` if `limit` is fractional.  If `n` is 9, `limit` is
  // 9.5, `i` is 9, and `a.length` is 10, then `limit > i` is true, but `i + 1` is not less than
  // `a.length`.
  void greaterThanFractional(int[] a, @LTLengthOf("#1") int n, int i) {
    double limit = n + 0.5;
    if (limit > i) {
      // `i` is less than `a.length`, but the Upper Bound Checker gives `i` the offset -0.5, which
      // does not imply that.
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "1") int k = i;
    }
  }

  // `limit > (f = i)` does not imply that `i` is less than `limit`, because rounding might make `f`
  // less than `i`.  If `n` is 16777216, `limit` is 16777216.5, `i` is 16777217, and `a.length` is
  // 16777217, then `f` is 16777216.0f, so `limit > (f = i)` is true, but `i` is not less than
  // `a.length`.
  void greaterThanFractionalRoundedFloat(int[] a, @LTLengthOf("#1") int n, int i) {
    double limit = n + 0.5;
    float f;
    if (limit > (f = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // The right operand contains a `float`, but the `int` value of `copy` converts to `double`
  // exactly, so `copy` has the compared value.  `limit` might be fractional, so the offset is not
  // stepped.
  void greaterThanTruncatedFloat(int[] a, @LTLengthOf("#1") double limit, float f) {
    int copy;
    if (limit > (copy = (int) f)) {
      @LTLengthOf("a") int j = copy;
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "1") int k = copy;
    }
  }

  void greaterThanInt(int[] a, @LTLengthOf("#1") int limit, int i) {
    if (limit > i) {
      @LTLengthOf(value = "a", offset = "1") int k = i;
    }
  }

  // Floating-point arithmetic rounds `i` before subtracting.  If `i` is 16777217 and `a.length` is
  // 16777216, then `(f = i) - 1` is 16777215.0f, which is less than `a.length`, but `i - 1` is not.
  void lessThanFloatSubtraction(int[] a, int i) {
    float f;
    if ((f = i) - 1 < a.length) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void lessThanFloatAddition(int[] a, int i, int z) {
    float f;
    if ((f = i) + z < a.length) {
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "z") int j = i;
    }
  }

  // Copying a `float` does not round it, so the copy keeps its bound.
  @PolyUpperBound float copyFloat(@PolyUpperBound float f) {
    float g = f;
    return g;
  }

  @PolyUpperBound float copyBoxedFloat(@PolyUpperBound Float f) {
    float g = f;
    return g;
  }

  // A conditional expression of type `float` might round its integral operand.
  void conditionalRoundsInt(int[] a, @LTLengthOf("#1") int n, boolean b) {
    float g = b ? n : 0f;
    // :: error: (assignment)
    @LTLengthOf("a") float h = g;
  }

  void lessThanIntSubtraction(int[] a, int i) {
    int k;
    if ((k = i) - 1 < a.length) {
      @LTEqLengthOf("a") int j = i;
    }
  }

  static class FloatHolder {
    float f;
  }

  // If `p` and `q` are the same object, then the assignment to `p.f` also changes `q.f`, and
  // rounding might make the stored value greater than `n`.
  void aliasedFloatField(
      int[] a, @LTLengthOf("#1") float g, @LTLengthOf("#1") int n, FloatHolder p, FloatHolder q) {
    q.f = g;
    p.f = n;
    // :: error: (assignment)
    @LTLengthOf("a") float use = q.f;
  }
}
