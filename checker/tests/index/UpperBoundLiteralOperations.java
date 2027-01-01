// Test case for operations on values whose upper-bound type is an exact literal.  The result of
// such an operation must be the exact result or a type that the result's value satisfies; it must
// not be bottom, which would make any array access with it type-check.

import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.UpperBoundLiteral;

public class UpperBoundLiteralOperations {
  void min() {
    int[] arr = new int[4];
    int eight = 8;
    int four = 4;
    // Math.min(eight, four) is 4.
    // :: error: [array.access.unsafe.high.constant]
    arr[Math.min(eight, four)] = 0;
    // :: error: [array.access.unsafe.high.constant]
    arr[Math.min(four, eight)] = 0;
    @UpperBoundLiteral(4) int alsoFour = Math.min(four, four);
    // :: error: [assignment]
    @UpperBoundLiteral(8) int notEight = Math.min(four, four);
  }

  void minWithLength(int[] a, @IndexFor("#1") int y) {
    int[] arr = new int[4];
    int eight = 8;
    // Math.min(eight, y) is at most y, which is less than a.length.
    a[Math.min(eight, y)] = 0;
    // :: error: [array.access.unsafe.high]
    arr[Math.min(eight, y)] = 0;
    a[Math.min(y, eight)] = 0;
    // :: error: [array.access.unsafe.high]
    arr[Math.min(y, eight)] = 0;
  }

  void minWithUnknown(int[] a, @NonNegative int y) {
    // Math.min(8, y) is at most 8, but it might differ from 8.
    // When y is 5 and a is empty, z is 5, which is not at most a.length.
    // :: error: [assignment]
    @LTLengthOf(value = "#1", offset = "-1") int z = Math.min(8, y) & 7;
  }

  void rightShift() {
    int[] arr = new int[4];
    int eight = 8;
    // eight >> 1 is 4.
    // :: error: [array.access.unsafe.high.constant]
    arr[eight >> 1] = 0;
    // :: error: [array.access.unsafe.high.constant]
    arr[eight >>> 1] = 0;
    int[] arr5 = new int[5];
    arr5[eight >> 1] = 0;
    arr5[eight >>> 1] = 0;
    @UpperBoundLiteral(4) int four = eight >> 1;
    // :: error: [assignment]
    @UpperBoundLiteral(8) int notEight = eight >> 1;
  }

  void rightShiftAmountOutOfRange() {
    long eight = 8;
    // eight >> 32 is 0, but an int shifted by 32 is unchanged.
    // :: error: [assignment]
    @UpperBoundLiteral(8) long notEight = eight >> 32;
    // :: error: [assignment]
    @UpperBoundLiteral(8) long notEight2 = eight >>> 32;
  }

  void rightShiftNegativeLiteral(@NonNegative @UpperBoundLiteral(-1) int contradictory) {
    // The annotations contradict each other, so the checker does not compute an exact result.
    // If it computed -1 >> 1, which is -1, then it would accept the assignment, although
    // -1 >>> 1 is Integer.MAX_VALUE.
    // :: error: [assignment]
    @UpperBoundLiteral(-1) int minusOne = contradictory >>> 1;
  }

  void and() {
    int[] arr = new int[4];
    int twelve = 12;
    int six = 6;
    // twelve & six is 4.
    // :: error: [array.access.unsafe.high.constant]
    arr[twelve & six] = 0;
    int[] arr5 = new int[5];
    arr5[twelve & six] = 0;
  }

  void andWithLength(int[] a, @IndexFor("#1") int y) {
    int[] arr = new int[4];
    int eight = 8;
    // eight & y is at most y, which is less than a.length.
    a[eight & y] = 0;
    // :: error: [array.access.unsafe.high]
    arr[eight & y] = 0;
    a[y & eight] = 0;
    // :: error: [array.access.unsafe.high]
    arr[y & eight] = 0;
  }

  void andWithUnknown(int[] a, @NonNegative int y) {
    // y & 6 is at most 6, but it might differ from 6.
    // :: error: [assignment]
    @UpperBoundLiteral(6) int six = y & 6;
    // :: error: [assignment]
    @UpperBoundLiteral(6) int six2 = 6 & y;
    // When y is 2 and a is empty, z is 2, which is not at most a.length.
    // :: error: [assignment]
    @LTLengthOf(value = "#1", offset = "-1") int z = Math.min(y & 6, 5) & 2;
  }

  void remainder(int[] a, @NonNegative int y) {
    // 8 % y is at most 8, but it might differ from 8.
    // :: error: [assignment]
    @UpperBoundLiteral(8) int eight = 8 % y;
    // When y is 5 and a is empty, z is 3, which is not at most a.length.
    // :: error: [assignment]
    @LTLengthOf(value = "#1", offset = "-1") int z = (8 % y) & 7;
  }

  void remainderOfLiterals() {
    int[] arr = new int[2];
    int eight = 8;
    int five = 5;
    // eight % five is 3.
    // :: error: [array.access.unsafe.high.constant]
    arr[eight % five] = 0;
    int[] arr4 = new int[4];
    arr4[eight % five] = 0;
    @UpperBoundLiteral(3) int three = eight % five;
  }

  void remainderFloatingPoint() {
    int n = 16777219;
    float f = 3;
    // n is converted to 16777220f, so n % f is 2.0f, not 1.
    // :: error: [assignment] :: warning: [cast.unsafe]
    @UpperBoundLiteral(1) int notOne = (int) (n % f);
  }

  void minFloatingPoint() {
    int n = 16777219;
    float f = 16777220;
    // Math.min(n, f) calls Math.min(float, float), which converts n to 16777220f.
    // :: error: [assignment] :: warning: [cast.unsafe]
    @UpperBoundLiteral(16777219) int notN = (int) Math.min(n, f);
  }

  void remainderByZero() {
    int eight = 8;
    int zero = 0;
    // eight % zero throws ArithmeticException at run time, so it has no value and its type is
    // bottom.  The checker must not crash.
    @UpperBoundLiteral(0) int noValue = eight % zero;
  }

  void remainderOfUnknownDivisorAnd(@NonNegative int y) {
    int eight = 8;
    // eight % y is at most 8, but it is not exactly 8; for y = 7, (eight % y) & 7 is 1.
    // :: error: [assignment]
    @UpperBoundLiteral(0) int notZero = (eight % y) & 7;
  }

  void andWithUnknownShift(int x) {
    int eight = 8;
    // eight & x is at most 8, but it is not exactly 8; for x = 0, (eight & x) >> 1 is 0.
    // :: error: [assignment]
    @UpperBoundLiteral(4) int notFour = (eight & x) >> 1;
  }

  void boundedByLiteral(@NonNegative int y) {
    if (y <= 4) {
      // y is at most 4, but it is not exactly 4.
      // :: error: [assignment]
      @UpperBoundLiteral(4) int notFour = y;
      // For y = 3, 8 % y is 2.
      // :: error: [assignment]
      @UpperBoundLiteral(0) int notZero = 8 % y;
      // For y = 3, y & 6 is 2.
      // :: error: [assignment]
      @UpperBoundLiteral(4) int notFour2 = y & 6;
      // For y = 3, Math.min(y, 8) is 3.
      // :: error: [assignment]
      @UpperBoundLiteral(4) int notFour3 = Math.min(y, 8);
      // For y = 3, y >> 1 is 1.
      // :: error: [assignment]
      @UpperBoundLiteral(2) int notTwo = y >> 1;
    }
    if (4 >= y) {
      // :: error: [assignment]
      @UpperBoundLiteral(4) int notFour = y;
    }
  }

  <T extends Integer> int minOfTypeVariable(T t) {
    // The checker must not crash.
    return Math.min(t, 3);
  }

  <T extends Integer> int andOfTypeVariable(T t) {
    // The checker must not crash.
    return t & 3;
  }

  <T extends Integer> int shiftOfTypeVariable(T t) {
    // The checker must not crash.
    return t >> 1;
  }
}
