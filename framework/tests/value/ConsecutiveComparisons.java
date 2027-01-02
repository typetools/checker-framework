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

  // A range of at most 10 values is represented as @IntVal rather than as @IntRange.
  void byteComparedToSmallRange(
      byte b, @IntRange(from = 125, to = 130) int i, @IntRange(from = 125, to = 130) int j) {
    if (b == i) {
      @IntRange(from = 125, to = 127) byte ok = b;
      // :: error: (assignment)
      @IntVal(125) byte wrongB = b;
      if (b == j) {
        @IntRange(from = 125, to = 130) int r = j;
        // :: error: (assignment)
        @IntVal(125) int wrongJ = j;
      }
    }
  }

  void smallRangeInLoopCondition(@IntRange(from = 120, to = 127) byte b) {
    while (b < 130) {
      @IntRange(from = 120, to = 127) byte ok = b;
      // :: error: (assignment)
      @IntVal(120) byte wrong = b;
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
