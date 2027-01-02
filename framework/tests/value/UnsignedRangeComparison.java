import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests a comparison that involves a range and an operand whose annotation writes a negative value
// as the unsigned number with the same bits:  as a `byte`, 200 is another way to write -56.  The
// comparison uses the run-time values, and refinement retains the way that the annotation writes
// them.
public class UnsignedRangeComparison {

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

  void unsignedByteRangeWithoutUpperBound(
      @Unsigned @IntRange(from = 200, to = Long.MAX_VALUE) byte b) {
    if (b < 5) {
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  @Unsigned @IntRange(from = 200, to = 250) byte byteField;

  void assignmentOfUnsignedByte(@Unsigned @IntRange(from = 200, to = 250) byte b) {
    int x;
    if ((x = b) < 225) {
      @IntRange(from = 200, to = 250) byte same = b;
      // :: error: (assignment)
      @IntVal(42) byte wrong = b;
    }
  }

  void assignmentOfUnsignedByteField() {
    int x;
    if ((x = this.byteField) < 225) {
      @IntRange(from = 200, to = 250) byte same = this.byteField;
      // :: error: (assignment)
      @IntVal(42) byte wrong = this.byteField;
    }
  }

  // 4278190079 is another way to write -16777217, which promotion to float rounds to -16777216.
  void unsignedIntRangeComparedToFloat(
      @Unsigned @IntRange(from = 4278190060L, to = 4278190079L) int i, @IntVal(-16777216) float f) {
    if (i < f) {
    } else {
      // :: error: (assignment)
      @IntVal(42) float wrong = f;
    }
  }

  void charValueRefinesInt(int j) {
    char c = 0;
    c--;
    if (c == j) {
      @IntVal(65535) int refined = j;
      // :: error: (assignment)
      @IntVal(-1) int wrong = j;
    }
  }
}
