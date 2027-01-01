import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that each of several comparisons refines a variable, even though a comparison promotes the
// variable to a type that has more values.
public class ConsecutiveComparisons {

  void charComparedToChar(char c) {
    if (c >= '0' && c <= '9') {
      @IntRange(from = '0', to = '9') char digit = c;
      // :: error: (assignment)
      @IntVal('0') char wrong = c;
    }
  }

  void byteComparedToInt(byte b) {
    if (b >= 0) {
      @IntRange(from = 0, to = 127) byte nonNegative = b;
      if (b < 20) {
        @IntRange(from = 0, to = 19) byte small = b;
        // :: error: (assignment)
        @IntVal(0) byte wrong = b;
      }
    }
  }

  void intComparedToLong(int i, long n) {
    if (i < n && i < 20 && i > 0) {
      @IntRange(from = 1, to = 19) int small = i;
      // :: error: (assignment)
      @IntVal(1) int wrong = i;
    }
  }

  void assignmentComparedToInt(char c) {
    int i;
    if ((i = c) >= '0' && c <= '9') {
      @IntRange(from = '0', to = '9') char digit = c;
    }
  }

  void loopCondition(byte b) {
    while (b < 1000) {
      if (b > 5) {
        @IntRange(from = 6, to = 127) byte big = b;
        // :: error: (assignment)
        @IntVal(6) byte wrong = b;
      }
      b++;
    }
  }
}
