// Test case for widening conversions of values whose upper-bound type is an exact literal.  A
// widening conversion to float can change the value, as converting 16777219 to float yields
// 16777220.  The result must not have the literal type of the original value.

import org.checkerframework.checker.index.qual.UpperBoundLiteral;

public class UpperBoundLiteralWidening {
  void floatOfLarge() {
    float rounded = 16777219;
    double three = 3;
    // rounded is 16777220, so rounded % three is 2, not 16777219 % 3, which is 1.
    // :: error: [assignment]
    @UpperBoundLiteral(1) int wrong = (int) (rounded % three);
  }

  void floatOfMaxValue() {
    float rounded = Integer.MAX_VALUE;
    // rounded is 2147483648.
    // :: error: [assignment]
    @UpperBoundLiteral(Integer.MAX_VALUE) float notRounded = rounded;
  }

  void unchanged() {
    // A widening conversion that does not change the value keeps the literal type.
    float exact = 16777220;
    double three = 3;
    @UpperBoundLiteral(2) int right = (int) (exact % three);
    long eight = 8;
    @UpperBoundLiteral(8) long l = eight;
  }
}
