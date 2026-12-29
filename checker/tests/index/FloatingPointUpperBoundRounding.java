import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.PolyUpperBound;
import org.checkerframework.common.value.qual.MinLen;

// A non-strict or equality floating-point comparison might hold only because it rounds an integral
// operand. If `i` is 16777217 and `a.length` is 16777216, then `(f = i) <= a.length` and
// `(f = i) == a.length` are true, because both operands round to 16777216.0f, but `i` is greater
// than `a.length`.
//
// The Upper Bound Checker does not permit annotations on floating-point types, and it never reports
// an assignment to a variable of such a type.  So these tests suppress the errors about annotated
// floating-point formal parameters, and they observe the bound of a floating-point value through a
// cast to `int`.
//
// A cast to `int` truncates toward zero, so it makes a negative fraction greater:  if `a.length` is
// 0 and `d` is -0.5, then `d` is less than `a.length`, but `(int) d` is not.  So a test that
// expects `(int) d` to be less than `a.length`, where `d` might be fractional, requires `a` to be
// non-empty.
@SuppressWarnings("anno.on.irrelevant") // gives a bound to a floating-point formal parameter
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
  void equalDoubles(int @MinLen(1) [] a, @LTLengthOf("#1") double limit, double d) {
    if (limit == d) {
      @LTLengthOf("a") int e = (int) d;
    }
  }

  // A non-strict comparison of two `double`s converts neither operand, so it does not round.
  void lessThanOrEqualDoubles(int @MinLen(1) [] a, @LTLengthOf("#1") double limit, double d) {
    if (d <= limit) {
      @LTLengthOf("a") int e = (int) d;
    }
    if (limit >= d) {
      @LTLengthOf("a") int e = (int) d;
    }
  }

  // Floating-point subtraction rounds, so a non-strict comparison of a difference of `double`s
  // does not refine the operands of the subtraction.
  void lessThanOrEqualDoubleSubtraction(int[] a, @LTLengthOf("#1") double limit, double d, int z) {
    if (d - z <= limit) {
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "-z") int e = (int) d;
    }
  }

  // An equality comparison of two `Double`s compares their identities.
  void equalBoxedDoubles(int @MinLen(1) [] a, @LTLengthOf("#1") Double limit, Double d) {
    if (limit == d) {
      double unboxed = d;
      @LTLengthOf("a") int e = (int) unboxed;
    }
  }

  // A `double` comparison converts an `int` exactly.
  void greaterThanOrEqualDoubles(int[] a, @LTEqLengthOf("#1") double limit, double d, int i) {
    if (limit >= d) {
      @LTEqLengthOf("a") int e = (int) d;
    }
    double c;
    if (limit >= (c = i)) {
      @LTEqLengthOf("a") int e = (int) c;
      @LTEqLengthOf("a") int j = i;
    }
  }

  // Converting `l` to `double` might round it.  But `d` holds the rounded value, which equals
  // `limit`.
  void equalDoubleAndConvertedLong(int[] a, @LTLengthOf("#1") double limit, long l) {
    double d;
    if (limit == (d = l)) {
      @LTLengthOf("a") int copy = (int) d;
      // :: error: (assignment)
      @LTLengthOf("a") long m = l;
    }
  }

  // Converting `f` to `double` is exact, so the comparison does not round.
  void equalDoubleAndFloat(int @MinLen(1) [] a, @LTLengthOf("#1") double limit, float f) {
    if (limit == f) {
      @LTLengthOf("a") int copy = (int) f;
    }
  }

  // Converting `i` to `double` is exact, so the comparison does not round.
  void equalDoubleAndInt(int[] a, @LTLengthOf("#1") double limit, int i) {
    if (limit == i) {
      @LTLengthOf("a") int copy = i;
    }
  }

  // Converting `n` to `float` might round it, even though converting the `float` to `double` is
  // exact.
  void equalDoubleAndRoundedFloat(int[] a, @LTLengthOf("#1") double limit, int n) {
    float f;
    if (limit == (f = n)) {
      // :: error: (assignment)
      @LTLengthOf("a") int m = n;
    }
  }

  // A conditional expression of type `float` might round its integral operand, so its value might
  // be greater than `n`.
  void equalDoubleAndConditionalFloat(
      int[] a, @LTLengthOf("#1") int n, @LTLengthOf("#1") float bounded, boolean b, double d) {
    if (d == (b ? n : bounded)) {
      // :: error: (assignment)
      @LTLengthOf("a") int e = (int) d;
    }
  }

  // The comparison converts neither operand, but the conditional expression might round `n`.  If
  // `n` is 67108870, `a.length` is 67108871, and `b` is true, then the conditional expression is
  // 67108872.0f, so `x == (b ? n : bounded)` is true for `x` equal to 67108872.0f.
  void equalFloatAndConditionalFloat(
      int[] a, @LTLengthOf("#1") int n, @LTLengthOf("#1") float bounded, boolean b, float x) {
    if (x == (b ? n : bounded)) {
      // :: error: (assignment)
      @LTLengthOf("a") int e = (int) x;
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
  void copyFloat(int @MinLen(1) [] a, @LTLengthOf("#1") float bounded) {
    float copy = bounded;
    @LTLengthOf("a") int use = (int) copy;
  }

  // Converting `n` to `float` might round it up, so `f` does not keep its bound.
  void convertIntToFloat(int[] a, @LTLengthOf("#1") int n) {
    float f = n;
    // :: error: (assignment)
    @LTLengthOf("a") int use = (int) f;
  }

  // Converting `s` to `float` is exact, so `f` keeps its bound.
  void convertShortToFloat(int[] a, @LTLengthOf("#1") short s) {
    float f = s;
    @LTLengthOf("a") int use = (int) f;
  }

  // A strict comparison holds for the unrounded operands too, because rounding is monotonic, and
  // the comparison rounds `a.length` to `float` as the assignment rounds `i`.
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

  // Converting `i` to `double` is exact.
  void lessThanDouble(int[] a, int i) {
    double d;
    if ((d = i) < a.length) {
      @LTLengthOf("a") int j = i;
    }
  }

  void greaterThanDouble(int[] a, int i) {
    double d;
    if (a.length > (d = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  // The comparison converts `f` to `double` exactly, but it does not round `a.length` to `float`
  // as the assignment rounds `i`.  If `i` and `a.length` are 16777217, then `f` is 16777216.0f, so
  // the comparison is true, but `i` is not less than `a.length`.
  void lessThanFloatAssignmentWidenedToDouble(int[] a, int i) {
    float f;
    double d;
    if ((d = (f = i)) < a.length) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // Converting `f = x` to `double` is exact, so `f` and `x` have the value that is compared.
  void comparedExactlyWidenedFloatAssignment(
      int @MinLen(1) [] a, @LTLengthOf("#1") double limit, float x) {
    float f;
    if (limit > (f = x)) {
      @LTLengthOf("a") int copyF = (int) f;
      @LTLengthOf("a") int copyX = (int) x;
    }
  }

  void comparedOrEqualExactlyWidenedFloatAssignment(
      int @MinLen(1) [] a, @LTLengthOf("#1") double limit, float x) {
    float f;
    if (limit >= (f = x)) {
      @LTLengthOf("a") int copyF = (int) f;
      @LTLengthOf("a") int copyX = (int) x;
    }
  }

  void equalExactlyWidenedFloatAssignment(
      int @MinLen(1) [] a, @LTLengthOf("#1") double limit, float x) {
    float f;
    if (limit == (f = x)) {
      @LTLengthOf("a") int copyF = (int) f;
      @LTLengthOf("a") int copyX = (int) x;
    }
  }

  // Boxing a `double` keeps the value that rounding to `float` gave it.  If `n` is 67108870 and
  // `a.length` is 67108871, then `boxed` is 67108872.0.
  void boxedRoundedFloatInDouble(int[] a, @LTLengthOf("#1") int n, int i) {
    Double boxed = (double) (float) n;
    double d = boxed;
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
    double e;
    if (d > (e = i)) {
      // :: error: (assignment)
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

  // The comparison `(double) f > i` implies that `i` is less than `f`, but rounding might make `f`
  // greater than `n`.  If `n` is 67108870 and `i` and `a.length` are 67108871, then `f` is
  // 67108872.0f, so the comparison is true, but `i` is not less than `a.length`.  (In `f > i`, by
  // contrast, Java would round `i` to a `float` too.)
  void greaterThanFloatVariableNoAssignment(int[] a, @LTLengthOf("#1") int n, int i) {
    float f = n;
    if ((double) f > i) {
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

  static class FloatBox {
    float v;
  }

  // `p` and `q` might be the same object, so the assignment to `p.v` might change `q.v`.  Rounding
  // might make the assigned value greater than `n`, so the bound of `n` does not hold for `q.v`.
  // If `a.length` is 67108871, `n` is 67108870, and `i` is 67108871, then `q.v` becomes
  // 67108872.0f, and the comparison is true, but `i` is not less than `a.length`.
  void roundedFloatThroughAlias(int[] a, @LTLengthOf("#1") int n, FloatBox p, FloatBox q, int i) {
    if (q.v < a.length - 1) {
      p.v = n;
      double d;
      if (q.v > (d = i)) {
        // :: error: (assignment)
        @LTLengthOf("a") int bad = (int) d;
      }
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

  // The cast to `float` might round `n` up, and `d` holds the rounded value.  If `n` is 67108870
  // and
  // `a.length` is 67108871, then `d` is 67108872.0.
  void greaterThanCastToFloatInDoubleVariable(int[] a, @LTLengthOf("#1") int n, int i) {
    double d = (float) n;
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
    double e;
    if (d > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // Casting `s` to `float` is exact, so `f` and `d` satisfy the bound of `s`.  But the Upper Bound
  // Checker does not propagate a bound through an explicit cast to a floating-point type.
  void castShortToFloat(int[] a, @LTLengthOf("#1") short s, @LTLengthOf("#1") char c) {
    float f = (float) s;
    // :: error: (assignment)
    @LTLengthOf("a") int useF = (int) f;
    double d = (float) s;
    // :: error: (assignment)
    @LTLengthOf("a") int useD = (int) d;
    double e = (float) c;
    // :: error: (assignment)
    @LTLengthOf("a") int useE = (int) e;
  }

  // Casting `s` to `float` is exact, so a bound that is written in the cast holds for `f` and `d`.
  void annotatedCastShortToFloat(int[] a, @LTLengthOf("#1") short s) {
    float f = (@LTLengthOf("a") float) s;
    @LTLengthOf("a") int useF = (int) f;
    double d = (@LTLengthOf("a") float) s;
    @LTLengthOf("a") int useD = (int) d;
  }

  // Casting `n` to `float` might round it up, so a bound that is written in the cast might not hold
  // for `f`.
  void annotatedCastIntToFloat(int[] a, @LTLengthOf("#1") int n) {
    float f = (@LTLengthOf("a") float) n;
    // :: error: (assignment)
    @LTLengthOf("a") int useF = (int) f;
  }

  // Boxing the `float` does not change it, so the bound that is written in the cast holds.
  void boxedAnnotatedCastShortToFloat(int[] a, @LTLengthOf("#1") short s) {
    Float boxed = (@LTLengthOf("a") float) s;
    float f = boxed;
    @LTLengthOf("a") int useF = (int) f;
  }

  // Casting `n` or `l` to `float` might round it up, and boxing keeps the rounded value.
  void boxedAnnotatedCastIntToFloat(int[] a, @LTLengthOf("#1") int n, @LTLengthOf("#1") long l) {
    Float boxedInt = (@LTLengthOf("a") float) n;
    float f = boxedInt;
    // :: error: (assignment)
    @LTLengthOf("a") int useF = (int) f;
    Float boxedLong = (@LTLengthOf("a") float) l;
    float g = boxedLong;
    // :: error: (assignment)
    @LTLengthOf("a") int useG = (int) g;
  }

  // Casting `s` to `float` and `n` to `double` does not round them, so a comparison with either
  // cast implies the bound for the other operand.  But the Upper Bound Checker does not propagate a
  // bound through an explicit cast to a floating-point type.  Casting `n` to `float` might round it
  // up, so a comparison with that cast does not imply the bound.
  void compareWithExactCast(
      int[] a, @LTLengthOf("#1") short s, @LTLengthOf("#1") int n, float f, double d, int i) {
    if ((float) s > f) {
      // :: error: (assignment)
      @LTLengthOf("a") int g = (int) f;
    }
    if ((float) s >= f) {
      // :: error: (assignment)
      @LTLengthOf("a") int g = (int) f;
    }
    if ((double) n > d) {
      // :: error: (assignment)
      @LTLengthOf("a") int e = (int) d;
    }
    double copy;
    if ((double) n >= (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int checked = (int) copy;
    }
    if ((float) n >= f) {
      // :: error: (assignment)
      @LTLengthOf("a") int g = (int) f;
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

  // `i < limit` does not imply `i + 1 <= limit` if `limit` is fractional.  If `limit` is 9.5, `i`
  // is 9, and `a.length` is 10, then `limit > i` is true, but `i + 1` is not less than `a.length`.
  void greaterThanFractionalParameter(int[] a, @LTLengthOf("#1") double limit, int i) {
    if (limit > i) {
      @LTLengthOf("a") int j = i;
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "1") int k = i;
    }
  }

  static void requireBound(int[] a, @LTLengthOf("#1") int x) {}

  // The `float` overload of Math.min rounds `n`, which might make it greater than its bound.  If
  // `n` is 67108870 and `a.length` is 67108871, then `Math.min(n, 67108872.0f)` is 67108872.0f.
  // The call is an argument, rather than the right-hand side of an assignment, so that the test
  // checks the type of the call itself.
  void mathMinFloatOverload(int[] a, @LTLengthOf("#1") int n) {
    // :: error: (argument)
    requireBound(a, (int) Math.min(n, 67108872.0f));
  }

  // A `float` literal is not rounded at run time, so the call keeps the bound of `limit`.
  void mathMinFloatLiteral(int @MinLen(1) [] a, @LTLengthOf("#1") float limit) {
    float m = Math.min(limit, 10f);
    @LTLengthOf("a") int copy = (int) m;
  }

  // The `double` overload of Math.min does not round an `int`.
  void mathMinDoubleOverload(int @MinLen(1) [] a, @LTLengthOf("#1") int n, double x) {
    requireBound(a, (int) Math.min(n, x));
    @LTLengthOf("a") int e = (int) Math.min(n, x);
  }

  // The `float` conditional expression rounds `n`, though its type is the type of `n`, and the type
  // of the call to Math.min comes from that type.  If `n` is 67108870 and `a.length` is 67108871,
  // then with `b` true, `d` is 67108872.0.
  void mathMinOfRoundedConditional(
      int[] a, @LTLengthOf("#1") int n, @LTLengthOf("#1") float boundedF, boolean b, int i) {
    double d = Math.min(b ? n : boundedF, 67108872.0f);
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
    float f = Math.min(b ? n : boundedF, 67108872.0f);
    // :: error: (assignment)
    @LTLengthOf("a") int fCopy = (int) f;
    double e;
    if (Math.min(b ? n : boundedF, 67108872.0f) > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  // No argument of the call to Math.min is rounded, so the bound of the call holds for its value.
  void mathMinOfFloats(
      int @MinLen(1) [] a, @LTLengthOf("#1") float x, @LTLengthOf("#1") float y, int i) {
    double d = Math.min(x, y);
    @LTLengthOf("a") int copy = (int) d;
    double e;
    if (Math.min(x, y) > (e = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  @LTLengthOf("#1") float boundedFloat(int[] a, @LTLengthOf("#1") float f) {
    return f;
  }

  // The declared bound of the result of `boundedFloat` holds for the returned `float`, so it holds
  // after the result is widened to `double`.
  void declaredFloatResult(int @MinLen(1) [] a, @LTLengthOf("#1") float f, int i) {
    double d = boundedFloat(a, f);
    @LTLengthOf("a") int copy = (int) d;
    double e;
    if (boundedFloat(a, f) > (e = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  @PolyUpperBound float polyFloat(@PolyUpperBound float f) {
    return f;
  }

  // The call converts `n` to `float`, which might round it up, but the result has the type of `n`.
  void polymorphicFloatResult(int[] a, @LTLengthOf("#1") int n, int i) {
    double d = polyFloat(n);
    // :: error: (assignment)
    @LTLengthOf("a") int copy = (int) d;
    double e;
    if (polyFloat(n) > (e = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
  }

  @PolyUpperBound double polyDouble(@PolyUpperBound double d) {
    return d;
  }

  // The inner call converts `n` to `float`, which might round it up, but the result of each call
  // has the type of `n`.  If `n` is 67108870, and `i` and `a.length` are 67108871, then the
  // comparison is true, but `i` is not less than `a.length`.
  void polymorphicDoubleResultOfRoundedFloat(int[] a, @LTLengthOf("#1") int n, int i) {
    double d = polyDouble(polyFloat(n));
    // :: error: (assignment)
    @LTLengthOf("a") int dCopy = (int) d;
    double copy;
    if (polyDouble(polyFloat(n)) > (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int checked = (int) copy;
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
    if (polyDouble(polyFloat(n)) >= (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int checked = (int) copy;
    }
  }

  // Converting `n` to `double` does not round it, so the bound of the call holds for its value.
  void polymorphicDoubleResultOfInt(int @MinLen(1) [] a, @LTLengthOf("#1") int n, int i) {
    double d = polyDouble(n);
    @LTLengthOf("a") int dCopy = (int) d;
    double copy;
    if (polyDouble(n) > (copy = i)) {
      @LTLengthOf("a") int j = i;
    }
  }

  // The inner conditional expression, of type `float`, rounds `n`, though its type is the type of
  // `n`.  If `n` is 67108870 and `i` and `a.length` are 67108871, then with both flags true, the
  // comparison is true, but `copy` is not less than `a.length`.
  void nestedConditionalRounds(
      int[] a,
      @LTLengthOf("#1") int n,
      @LTLengthOf("#1") float boundedF,
      @LTLengthOf("#1") double boundedD,
      boolean outer,
      boolean inner,
      int i) {
    double copy;
    if ((outer ? (inner ? n : boundedF) : boundedD) >= (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int checked = (int) copy;
    }
    if ((outer ? (inner ? n : boundedF) : boundedD) > (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
    if ((outer ? (float) n : boundedD) > (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int j = i;
    }
    double d = outer ? (float) n : boundedD;
    // :: error: (assignment)
    @LTLengthOf("a") int e = (int) d;
  }

  // No arm of the conditional expression is rounded, so its bound holds for its value.
  void nestedConditionalDoesNotRound(
      int @MinLen(1) [] a,
      @LTLengthOf("#1") int n,
      @LTLengthOf("#1") float boundedF,
      @LTLengthOf("#1") double boundedD,
      boolean outer,
      boolean inner,
      int i) {
    double copy;
    if ((outer ? (inner ? boundedD : n) : boundedF) >= (copy = i)) {
      @LTLengthOf("a") int checked = (int) copy;
    }
    if ((outer ? (inner ? boundedD : n) : boundedF) > (copy = i)) {
      @LTLengthOf("a") int j = i;
    }
    double d = outer ? (inner ? boundedD : n) : boundedF;
    @LTLengthOf("a") int e = (int) d;
  }

  // The declared bound of the `float` parameter `limit` holds for its value.  Rounding `i` to a
  // `float` is monotonic and does not change `limit`, so `limit > i` implies that `i` is less than
  // `limit`.  But `limit` might be fractional, so `i + 1` might not be less than `a.length`.
  void greaterThanFloatParameter(
      int @MinLen(1) [] a, @LTLengthOf("#1") float limit, float x, int i) {
    if (limit > x) {
      @LTLengthOf("a") int copy = (int) x;
    }
    if (limit > i) {
      @LTLengthOf("a") int j = i;
      // :: error: (assignment)
      @LTLengthOf(value = "a", offset = "1") int k = i;
    }
    if (limit >= x) {
      @LTEqLengthOf("a") int copy = (int) x;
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

  // A conditional expression of type `float` might round its integral operand.  The other operand
  // satisfies the bound, so only the conversion of `n` can invalidate it.
  void conditionalRoundsInt(
      int[] a, @LTLengthOf("#1") int n, @LTLengthOf("#1") float bounded, boolean b) {
    float g = b ? n : bounded;
    // :: error: (assignment)
    @LTLengthOf("a") int h = (int) g;
  }

  // A conditional expression of type `float` whose operands are not rounded keeps their common
  // bound.
  void conditionalOfFloats(
      int @MinLen(1) [] a, @LTLengthOf("#1") float x, @LTLengthOf("#1") float y, boolean b) {
    float g = b ? x : y;
    @LTLengthOf("a") int h = (int) g;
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
    @LTLengthOf("a") int use = (int) q.f;
  }

  // The `double` overload of Math.min does not round `(float) n`, but the cast already did, and
  // the call has the bound of `n`.  If `n` is 67108870, `a.length` is 67108871, and `i` is
  // 67108871, then the comparisons are true, because `(float) n` is 67108872.0f.
  void mathMinDoubleOfRoundedFloat(int[] a, @LTLengthOf("#1") int n, double e, int i) {
    if (Math.min((float) n, 67108872.0) > e) {
      // :: error: (assignment)
      @LTLengthOf("a") int bad = (int) e;
    }
    double copy;
    if (Math.min((float) n, 67108872.0) > (copy = i)) {
      // :: error: (assignment)
      @LTLengthOf("a") int bad = i;
    }
  }

  // The `double` overload of Math.min converts `n` exactly, so the call has a valid bound.
  void mathMinDoubleOfInt(int @MinLen(1) [] a, @LTLengthOf("#1") int n, double d, double e) {
    if (Math.min(n, d) > e) {
      @LTLengthOf("a") int ok = (int) e;
    }
  }

  // An identity cast does not round its operand, so the comparison implies the bound for `d`.  But
  // the Upper Bound Checker does not propagate a bound through an explicit cast to a floating-point
  // type.
  void identityCast(int[] a, @LTLengthOf("#1") double limit, double d) {
    if (d <= (double) limit) {
      // :: error: (assignment)
      @LTLengthOf("a") int checked = (int) d;
    }
  }
}
