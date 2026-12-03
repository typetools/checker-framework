// Test case for operations on values whose upper-bound type is an exact literal.  The result of
// such an operation must be the exact result or a type that the result's value satisfies; it must
// not be bottom, which would make any array access with it type-check.

import org.checkerframework.checker.index.qual.IndexFor;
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
}
