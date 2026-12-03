// Test case for operations on values whose upper-bound type is an exact literal, such as type
// variables bounded by an @UpperBoundLiteral type.  The result of such an operation must not be
// bottom, which would make any array access with it type-check.

import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.UpperBoundLiteral;

public class TypeVarUpperBoundLiteral {
  <
          T extends @NonNegative @UpperBoundLiteral(8) Integer,
          U extends @NonNegative @UpperBoundLiteral(4) Integer>
      void min(T t, U u) {
    int[] arr = new int[4];
    // Math.min(t, u) is 4.
    // :: error: [array.access.unsafe.high]
    arr[Math.min(t, u)] = 0;
    // :: error: [array.access.unsafe.high]
    arr[Math.min(u, t)] = 0;
  }

  <T extends @NonNegative @UpperBoundLiteral(8) Integer> void rightShift(T t) {
    int[] arr = new int[4];
    // t >> 1 is 4.
    // :: error: [array.access.unsafe.high]
    arr[t >> 1] = 0;
    // :: error: [array.access.unsafe.high]
    arr[t >>> 1] = 0;
  }

  <
          T extends @NonNegative @UpperBoundLiteral(12) Integer,
          U extends @NonNegative @UpperBoundLiteral(6) Integer>
      void and(T t, U u) {
    int[] arr = new int[4];
    // t & u is 4.
    // :: error: [array.access.unsafe.high]
    arr[t & u] = 0;
  }

  void decrementFloat() {
    float exact = 16777216;
    --exact;
    // Floating-point rounding makes --rounded equal to 33554432.
    float rounded = 33554432;
    --rounded;
  }
}
