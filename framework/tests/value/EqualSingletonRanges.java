import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests a comparison of two operands that are known to have the same single value.
public class EqualSingletonRanges {

  void equalToLiteral(@IntRange(from = 5, to = 5) int i) {
    if (i == 5) {
      @IntVal(5) int j = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    } else {
      // This branch is unreachable.
      @IntVal(42) int j = i;
    }
  }

  void notEqualToVariable(
      @IntRange(from = 5, to = 5) int i, @IntRange(from = 5, to = 5) int other) {
    if (i != other) {
      // This branch is unreachable.
      @IntVal(42) int j = i;
    } else {
      @IntVal(5) int j = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }

  void notEqualToDouble(@IntRange(from = 5, to = 5) int i, @DoubleVal(5.0) double d) {
    if (d != i) {
      // This branch is unreachable.
      @IntVal(42) int j = i;
    } else {
      @IntVal(5) int j = i;
      // :: error: (assignment)
      @IntVal(42) int wrong = i;
    }
  }
}
