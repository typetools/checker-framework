import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.ArrayLenRange;
import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests the refinement of an integral operand that a comparison widens to a floating-point type.
public class WidenedComparisonOperand {

  void intValEqualsFloat(@IntVal({5, 16777217}) int i) {
    float f = 16777216f;
    if (i == f) {
      // `(float) 16777217` is 16777216f.
      @IntVal(16777217) int j = i;
      // :: error: (assignment)
      @IntVal(42) int x = i;
    }
  }

  void intRangeEqualsFloat(@IntRange(from = 16777217, to = 16777300) int i) {
    float f = 16777216f;
    if (i == f) {
      // `(float) 16777217` is 16777216f.
      // :: error: (assignment)
      @IntVal(42) int x = i;
    }
  }

  void intRangeGreaterThanFloat(@IntRange(from = 0, to = 16777300) int i) {
    float f = 16777216f;
    if (i > f) {
    } else {
      // `i` might be 16777217, because `(float) 16777217` is 16777216f.
      // :: error: (assignment)
      @IntRange(from = 0, to = 16777216) int j = i;
    }
  }

  void longRangeEqualsDouble(@IntRange(from = 9007199254740993L, to = 9007199254741100L) long l) {
    double d = 9007199254740992.0;
    if (l == d) {
      // `(double) 9007199254740993L` is 9007199254740992.0.
      // :: error: (assignment)
      @IntVal(42) long x = l;
    }
  }

  void longRangeEqualsTwoToThe63(
      @IntRange(from = 9223372036854775700L, to = Long.MAX_VALUE) long l) {
    double d = 0x1p63;
    if (l == d) {
      // `(double) Long.MAX_VALUE` is 2^63.
      // :: error: (assignment)
      @IntVal(42) long x = l;
    }
  }

  void intRangeLessThanFloatExact(@IntRange(from = 0, to = 100) int i) {
    float f = 10.5f;
    if (i < f) {
      // Every value of `i` converts to float exactly.
      @IntRange(from = 0, to = 10) int j = i;
    }
  }

  void narrowingCastOfSmallValue(
      @IntRange(from = 0, to = 100) int j, @IntRange(from = 0, to = 10) byte b) {
    if (j == (double) (byte) (float) b) {
      // Every byte converts to float exactly.
      @IntRange(from = 0, to = 10) int k = j;
    }
  }

  void intRangeLessThanDouble(@IntRange(from = Integer.MIN_VALUE, to = 100) int i) {
    double d = 10.5;
    if (i < d) {
      // Every int converts to double exactly.
      @IntRange(from = Integer.MIN_VALUE, to = 10) int j = i;
    }
  }

  void floatVariableFromLargeInt(
      @IntRange(from = 16777217, to = 16777219) int i, @IntRange(from = 0, to = 16777216) int j) {
    float f = i;
    if (j == f) {
      // If `i` is 16777217, then `f` is 16777216f, so `j` might be 16777216.
      // :: error: (assignment)
      @IntVal(42) int x = j;
    }
  }

  void doubleVariableFromLargeLong(
      @IntRange(from = 9007199254740993L, to = 9007199254740995L) long l,
      @IntRange(from = 0, to = 9007199254740992L) long m) {
    double d = l;
    if (m == d) {
      // If `l` is 9007199254740993L, then `d` is 9007199254740992.0, so `m` might be
      // 9007199254740992L.
      // :: error: (assignment)
      @IntVal(42) long x = m;
    }
  }

  void doubleVariableFromFloatCast(
      @IntRange(from = 16777217, to = 16777300) int i, @IntRange(from = 0, to = 16777216) int j) {
    double d = (float) i;
    if (j == d) {
      // If `i` is 16777217, then `(float) i` is 16777216f, so `d` is 16777216.0 and `j` might be
      // 16777216.
      // :: error: (assignment)
      @IntVal(42) int x = j;
    }
  }

  // Every int converts to double exactly, even if the int's range is not known.
  void unannotatedIntEqualsDouble(int i, @IntRange(from = 5, to = 20) int j) {
    if (i == (double) j) {
      @IntRange(from = 5, to = 20) int k = i;
    }
  }

  void castFloatVariableFromLargeInt(
      @IntRange(from = 16777217, to = 16777300) int i, @IntRange(from = 0, to = 16777216) int j) {
    float f = i;
    if (j == (int) f) {
      // If `i` is 16777217, then `f` is 16777216f and `(int) f` is 16777216, so `j` might be
      // 16777216.
      // :: error: (assignment)
      @IntVal(42) int x = j;
    }
  }

  void narrowingCastOfExactWidening(
      @IntRange(from = 0, to = 100) int i, @IntRange(from = 0, to = 1000) int j) {
    if (j == (int) (float) i) {
      // Every value of `i` converts to float exactly.
      @IntRange(from = 0, to = 100) int k = j;
    }
  }

  void intRangeComparedToFloatZero(@IntRange(from = -20000000, to = 20000000) int i) {
    if (i > 0f) {
      // Rounding to float might change `i`, but not its sign.
      @IntRange(from = 1, to = 20000000) int j = i;
    } else {
      @IntRange(from = -20000000, to = 0) int k = i;
    }
  }

  void intRangeLessThanSmallFloat(@IntRange(from = 0, to = Integer.MAX_VALUE) int i) {
    if (i < 100f) {
      // Rounding to float might change `i`, but not whether it is less than 100.
      @IntRange(from = 0, to = 99) int j = i;
    } else {
      @IntRange(from = 100, to = Integer.MAX_VALUE) int k = i;
    }
  }

  void intRangeLessThanLargestExactFloat(@IntRange(from = 0, to = Integer.MAX_VALUE) int i) {
    if (i < 16777215f) {
      // Every int less than 16777215 converts to float exactly.
      @IntRange(from = 0, to = 16777214) int j = i;
    }
  }

  void longRangeLessThanSmallDouble(@IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    if (l < 1e9) {
      // Rounding to double might change `l`, but not whether it is less than 1e9.
      @IntRange(from = 0, to = 999999999) long m = l;
    }
  }

  void floatVariableFromLargeIntVal(@IntVal(16777217) int i) {
    float f = i;
    if (f > 0d) {
      // `f` is 16777216f, so this branch is reachable.
      @DoubleVal(16777216) float ok = f;
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // The literal 20_000_000f is exact, and every value of `i` converts to double exactly.
  void intRangeLessThanLargeFloatLiteral(@IntRange(from = 19999990, to = 20000010) int i) {
    if (i < (double) 20_000_000f) {
      @IntRange(from = 19999990, to = 19999999) int j = i;
    }
  }

  void explicitCastOfFloatVariableFromLargeIntVal(@IntVal(16777217) int i) {
    float f = i;
    // `f` is 16777216f, and so is `(double) f`.
    @DoubleVal(16777216) double d = (double) f;
    if ((double) f > 0d) {
      // `f` is 16777216f, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  void explicitCastOfFloatVariableComparedToRange(
      @IntVal(16777217) int i, @IntRange(from = -10, to = 0) int k) {
    float f = i;
    if ((double) f > k) {
      // `f` is 16777216f, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // Rounding cannot change whether `f` is greater than a value of `k`, so the comparison refines
  // `f`, but to the rounded value of `i`.
  void floatVariableComparedToSmallRange(
      @IntVal(16777217) int i, @IntRange(from = 0, to = 10) int k) {
    float f = i;
    if (f > k) {
      // `f` is 16777216f, so this branch is reachable.
      @DoubleVal(16777216) float ok = f;
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  void doubleVariableFromCastToFloat(
      @IntRange(from = 16777217, to = 16777300) int i,
      int @ArrayLenRange(from = 0, to = 16777216) [] a) {
    // If `i` is 16777217, then `(float) i` is 16777216f, and so is `d`.
    double d = (float) i;
    if (d == (double) a.length) {
      // If `i` is 16777217, then `d` is 16777216.0, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) double wrong = d;
    }
  }

  void nestedAssignmentThatRounds(@IntRange(from = 16777217, to = 16777300) int i) {
    float f;
    double d;
    if ((d = (f = i)) == 16777216.0) {
      // If `i` is 16777217, then `f` is 16777216f and `d` is 16777216.0, so this branch is
      // reachable.
      // :: error: (assignment)
      @DoubleVal(0) double wrongD = d;
      // :: error: (assignment)
      @DoubleVal(0) float wrongF = f;
    }
  }

  // The annotation of `d` is a @DoubleVal that describes its run-time value, which no conversion
  // rounded, even though it is beyond the precision of `float`.
  void longRangeLessThanExactDoubleVariable(@IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    double d = 20_000_000.0;
    if (l < d) {
      @IntRange(from = 0, to = 19999999) long m = l;
    }
  }

  void floatVariableFromSmallInt(
      @IntRange(from = 0, to = 100) int i, @IntRange(from = 0, to = 1000) int j) {
    float f = i;
    if (j == f) {
      // Every value of `i` converts to float exactly.
      @IntRange(from = 0, to = 100) int k = j;
    }
  }

  void floatVariableFromSmallIntVal(@IntVal(1) int i) {
    float f = i;
    @IntVal(1) float before = f;
    if (f > 0d) {
      // `(float) 1` is 1f, so the refinement keeps the integer annotation.
      @IntVal(1) float after = f;
    }
  }

  // The annotation of `d` is a @DoubleVal that describes its run-time value, even though a `float`
  // cannot represent that value.
  void longRangeLessThanDoubleBeyondFloatPrecision(
      @IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    double d = 16777217d;
    if (l < d) {
      @IntRange(from = 0, to = 16777216) long m = l;
    }
  }

  void doubleVariableFromFloatConditional(
      boolean b, @IntVal(16777217) int i, @IntRange(from = 0, to = 16777216) int j) {
    // If `b` is true, then `f` is 16777216f.
    float f = b ? i : 33554432f;
    double d = f;
    if (j == d) {
      // If `b` is true, then `j` can be 16777216, so this branch is reachable.
      // :: error: (assignment)
      @IntVal(42) int wrong = j;
    }
  }

  void floatConditionalComparedToZero(boolean b, @IntVal(16777217) int i) {
    // If `b` is true, then `f` is 16777216f.
    float f = b ? i : 33554432f;
    if (f > 0d) {
      // Both values of `f` are positive, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // `l` is 2^62 + 2^38 + 1.  Converting it to `float` directly yields 2^62 + 2^39, but converting
  // it
  // to `double` yields 2^62 + 2^38, which is halfway between two `float`s and rounds to 2^62.
  void doubleVariableFromLongFloatConditional(boolean b) {
    long l = 4611686293305294849L;
    float f = b ? l : 0f;
    double d = f;
    if (d > 0x1.0p62) {
      // If `b` is true, then `d` is 2^62 + 2^39, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) double wrong = d;
    }
  }

  // The range of `i` is too wide to enumerate, but every value in it rounds to 268435456f.
  void floatVariableFromWideIntRangeEqualsDouble(
      @IntRange(from = 268435457, to = 268435468) int i) {
    float f = i;
    if (f == 268435456d) {
      @DoubleVal(268435456) float result = f;
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // `n` is 2^62 + 2^38 + 1.  Converting it to `float` directly yields 2^62 + 2^39, but the join
  // converts it to `double`, which yields 2^62 + 2^38, halfway between two `float`s.
  void floatVariableFromLongFloatConditional(boolean b) {
    long n = 4611686293305294849L;
    float f = b ? n : 0f;
    if (f > 0x1p62f) {
      // If `b` is true, then `f` is 2^62 + 2^39, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // `d` is exactly 16777217.0, though a `float` cannot represent that value.
  void longRangeLessThanDoubleFromIntVal(
      @IntVal(16777217) int n, @IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    double d = n;
    if (l < d) {
      @IntRange(from = 0, to = 16777216) long bounded = l;
    }
  }

  void assignmentThatRoundsEqualToFloat(@IntVal(16777217) int i) {
    float f;
    float g = 16777216f;
    if ((f = i) == g) {
      // `f` is 16777216f, but `i` is 16777217.
      @IntVal(16777217) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  // An annotation can write a negative value as the unsigned number with the same bits:  as a
  // `byte`, 200 is another way to write -56.  Refinement must retain the way that the annotation
  // writes the value.

  void unsignedByteNotEqual(@Unsigned @IntVal(200) byte b) {
    if (b != 5) {
      @IntVal(200) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedByteRightOperand(@Unsigned @IntVal(200) byte b) {
    if (5 != b) {
      @IntVal(200) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedByteEqualsSignedValue(@Unsigned @IntVal(200) byte b) {
    if (b == -56) {
      // The run-time value of `b` is -56, so this branch is reachable.
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedByteTwoValues(@Unsigned @IntVal({5, 200}) byte b) {
    if (b != 5) {
      @IntVal(200) byte refined = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    } else {
      @IntVal(5) byte refined = b;
    }
  }

  void unsignedShortNotEqual(@Unsigned @IntVal(40000) short s) {
    if (s != 5) {
      @IntVal(40000) short same = s;
      // :: error: (assignment)
      @IntVal(42) short wrong = s;
    }
  }

  void unsignedIntNotEqualInt(@Unsigned @IntVal(4000000000L) int i) {
    if (i != 5) {
      @IntVal(4000000000L) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void unsignedIntNotEqualLong(@Unsigned @IntVal(4000000000L) int i) {
    if (i != 5L) {
      @IntVal(4000000000L) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  // An @IntRange annotation can also write negative values as unsigned numbers.  The comparison
  // uses the run-time values, and refinement retains the way that the annotation writes them.

  void unsignedIntRangeEqualsFloat(
      @Unsigned @IntRange(from = 4000000001L, to = 4000000100L) int i) {
    float f = i;
    if (i == f) {
      @IntRange(from = 4000000001L, to = 4000000100L) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void unsignedIntRangeLessThanInt(
      @Unsigned @IntRange(from = 4000000001L, to = 4000000100L) int i) {
    if (i < 5) {
      @IntRange(from = 4000000001L, to = 4000000100L) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void unsignedByteRangeLessThanInt(@Unsigned @IntRange(from = 200, to = 250) byte b) {
    if (b < 5) {
      @IntRange(from = 200, to = 250) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedByteRangeRefinesInt(
      @Unsigned @IntRange(from = 200, to = 250) byte b, @IntRange(from = -100, to = 100) int j) {
    if (b == j) {
      @IntRange(from = -56, to = -6) int refined = j;
      // :: error: (assignment)
      @IntVal(42) int wrong = j;
    }
  }

  void unsignedByteValueRefinesInt(
      @Unsigned @IntVal(200) byte b, @IntRange(from = -100, to = 100) int j) {
    if (b == j) {
      @IntVal(-56) int refined = j;
      // :: error: (assignment)
      @IntVal(42) int wrongJ = j;
      @IntVal(200) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrongB = b;
    }
  }

  // The assignment in each of the next three methods converts the run-time value of its right-hand
  // side, such as -56, to `float`.  The comparison permits that value, but the annotation of the
  // right-hand side writes the value differently, such as 200.

  void unsignedByteInAssignment(@Unsigned @IntVal(200) byte b) {
    float f;
    if ((f = b) != 5f) {
      @IntVal(200) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedByteRangeInAssignment(@Unsigned @IntRange(from = 200, to = 250) byte b) {
    float f;
    if ((f = b) < 5f) {
      @IntRange(from = 200, to = 250) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void unsignedIntInAssignment(@Unsigned @IntVal(4000000000L) int i) {
    double d;
    if ((d = i) != 5.0) {
      @IntVal(4000000000L) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  // The annotation of the right-hand side writes the run-time value, so the comparison refines the
  // right-hand side.

  void rangeWithoutUpperBoundInAssignment(@IntRange(from = 5) int i) {
    double d;
    if ((d = i) < 20.0) {
      @IntRange(from = 5, to = 19) int refined = i;
    }
  }

  void positiveByteInAssignment(@Positive byte b) {
    float f;
    if ((f = b) < 20f) {
      @IntRange(from = 1, to = 19) byte refined = b;
    }
  }

  void roundedFloatGreaterThanSmallRange(
      @IntVal(16777217) int i, @IntRange(from = 0, to = 10) int k) {
    float f = i;
    if (f > k) {
      // `f` is 16777216f, so this branch is reachable.
      // :: error: (assignment)
      @DoubleVal(42) float wrong = f;
    }
  }

  void partlyRoundedFloatGreaterThanSmallRange(
      @IntVal({5, 16777219}) int i, @IntRange(from = 6, to = 10) int k) {
    float f = i;
    if (f > k) {
      // `f` can be 16777220f, which is greater than every value of `i`.
      // :: error: (assignment)
      @DoubleVal(5) float wrong = f;
    }
  }

  void roundedFloatGreaterThanNonPositiveRange(
      @IntVal(16777217) int i, @IntRange(from = -10, to = 0) int k) {
    float f = i;
    if (f > k) {
      // `f` is 16777216f, so this branch is reachable.
      @DoubleVal(16777216) float ok = f;
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  void floatFromWideRangeGreaterThanSmallRange(
      @IntRange(from = 16777217, to = 16777300) int i, @IntRange(from = 5, to = 5) int k) {
    float f = i;
    if (f > k) {
      @IntRange(from = 16777216, to = 16777300) float ok = f;
      // If `i` is 16777217, then `f` is 16777216f.
      // :: error: (assignment)
      @IntRange(from = 16777217, to = 16777300) float wrong = f;
    }
  }

  void doubleFromWideRangeGreaterThanSmallRange(
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) long l,
      @IntRange(from = 5, to = 5) int k) {
    double d = l;
    if (d > k) {
      @IntRange(from = 9007199254740992L, to = 9007199254741100L) double ok = d;
      // If `l` is 9007199254740993L, then `d` is 9007199254740992.0.
      // :: error: (assignment)
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) double wrong = d;
    }
  }

  // No `float` is 16777217, so `f` might be 16777216f.
  void floatDeclaredWithUnrepresentableBound(
      @IntRange(from = 16777217, to = 16777300) float f, @IntRange(from = 5, to = 5) int k) {
    // `g` is unannotated, so its type is the refined type even if that is not a subtype of the
    // declared type of `f`.
    float g = f;
    if (g > k) {
      @IntRange(from = 16777216, to = 16777300) float ok = g;
      // :: error: (assignment)
      @IntRange(from = 16777217, to = 16777300) float wrong = g;
    }
  }

  void floatDeclaredWithRepresentableBounds(
      @IntRange(from = 0, to = 16777216) float f, @IntRange(from = 5, to = 5) int k) {
    if (f > k) {
      @IntRange(from = 6, to = 16777216) float ok = f;
      // :: error: (assignment)
      @IntRange(from = 7, to = 16777216) float wrong = f;
    }
  }

  // Each comparison below converts an integral operand to a floating-point type, which might round
  // it.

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
      @IntRange(from = 16777215, to = 16777216) float refined = f;
    }
    if (f >= l) {
      // :: error: (assignment)
      @IntRange(from = 0, to = 1) float g = f;
      @IntRange(from = 16777215, to = 16777216) float refined = f;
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

  // The largest double less than 2^63 is 9223372036854774784, which is 2^63 - 1024.

  void atMostLargestDoubleBelowTwoToThe63(@IntRange(from = 0) long l) {
    if (l <= 9223372036854774784.0) {
      // `l` might be 9223372036854775295L, which is 2^63 - 513 and which converts to 2^63 - 1024.
      // :: error: (assignment)
      @IntRange(from = 0, to = 9223372036854774784L) long x = l;
    }
    if (l < 9223372036854774784.0) {
      @IntRange(from = 0, to = 9223372036854774783L) long x = l;
    }
  }

  void equalsSmallestDoubleAboveMinusTwoToThe63(@IntRange(from = Long.MIN_VALUE, to = 0) long l) {
    if (l == -9223372036854774784.0) {
      // `l` might be -9223372036854775295L, which converts to -2^63 + 1024.
      // :: error: (assignment)
      @IntRange(from = -9223372036854774784L, to = 0) long x = l;
      @IntRange(from = Long.MIN_VALUE, to = -9223372036854773760L) long y = l;
    }
    if (l > -9223372036854774784.0) {
      @IntRange(from = -9223372036854774783L, to = 0) long x = l;
    }
  }

  void longRangeEqualsMinusTwoToThe63(
      @IntRange(from = Long.MIN_VALUE, to = -9223372036854775700L) long l) {
    if (l == -0x1p63) {
      // Every value of `l` converts to -2^63.
      // :: error: (assignment)
      @IntRange(from = Long.MIN_VALUE, to = Long.MIN_VALUE) long x = l;
    }
  }

  void intRangeRefinedNearFloat(@IntRange(from = 0, to = 16777300) int i) {
    if (i == 16777216f) {
      // `(float) 16777217` is 16777216f.
      // :: error: (assignment)
      @IntRange(from = 0, to = 16777216) int wrong = i;
      @IntRange(from = 16777215, to = 16777218) int x = i;
    }
    if (i > 16777216f) {
      // `(float) 16777217` is 16777216f, so `i` is at least 16777218.
      @IntRange(from = 16777217, to = 16777300) int x = i;
    } else {
      @IntRange(from = 0, to = 16777218) int x = i;
    }
  }

  // As for `floatVariableComparedToSmallRange`, with a range of nonpositive values.
  void floatVariableComparedToNonpositiveRange(
      @IntVal(16777217) int i, @IntRange(from = -10, to = 0) int k) {
    float f = i;
    if (f > k) {
      // `f` is 16777216f, so this branch is reachable.
      @DoubleVal(16777216) float ok = f;
      // :: error: (assignment)
      @DoubleVal(0) float wrong = f;
    }
  }

  // The left operand is read before the right operand assigns to `i`, so the comparison does not
  // refine `i` by the left operand's value.
  void rightOperandAssignsToLeftOperand(@IntVal(16777217) int i) {
    if (i <= ((i = 16777216) + 0f)) {
      // Both sides are 16777216f, so this branch is reachable.
      @IntVal(16777216) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void rightOperandAssignsToIntLeftOperand(@IntVal(3) int i) {
    if (i == (i = 5)) {
      // `3 == 5` is false, so this branch is unreachable.
    } else {
      @IntVal(5) int same = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  // Each `long` in the range converts to 0x1.0000000000001p62 as a `double`, but to 0x1p62 as a
  // `float`.
  void longRangeAssignedToFloat(
      @IntRange(from = 0x4000000000000400L, to = 0x400000000000040aL) long n,
      @IntVal(0x4000000000000400L) long m) {
    @DoubleVal(0x1.0000000000001p62) double d = n;
    @DoubleVal(0x1p62) float ok = n;
    // :: error: (assignment)
    @DoubleVal(0x1.0000000000001p62) float wrong = n;
    @DoubleVal(0x1p62) float ok2 = m;
    // :: error: (assignment)
    @DoubleVal(0x1.0000000000001p62) float wrong2 = m;
  }
}
