import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that refinement accounts for the rounding that occurs when a comparison promotes an
// integral operand to a floating-point type.  For example, promotion to float rounds 16777217 to
// 16777216, and promotion to double rounds 9007199254740993 to 9007199254740992.
public class PromotionRounding {

  void refineFloat(@IntRange(from = -16777236, to = -16777217) int i, @IntVal(-16777216) float f) {
    if (i < f) {
    } else {
      // :: error: (assignment)
      @IntVal(42) float wrong = f;
    }
    if (i == f) {
      // :: error: (assignment)
      @IntVal(42) float wrong = f;
    }
  }

  void refineInt(@IntRange(from = 16777217, to = 16777300) int i, @IntVal(16777216) float f) {
    if (i <= f) {
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
    if (i == f) {
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
    if (i != f) {
    } else {
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void refineLong(
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) long n,
      @IntVal(9007199254740992L) double d) {
    if (d >= n) {
      // :: error: (assignment)
      @IntVal(42) long wrong = n;
    }
  }

  // Refinement is exact for values that the floating-point type represents exactly.
  void smallValues(@IntRange(from = -100, to = 100) int i, @IntVal(5) float f) {
    if (i <= f && i >= 0) {
      @IntRange(from = 0, to = 5) int ok = i;
    }
    if (i == f) {
      @IntVal(5) int ok = i;
    }
  }
}
