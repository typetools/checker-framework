// Test case for refinement by `==` when the two operands have incomparable types.
// In the then branch, each operand should have the greatest lower bound of the two types.

import org.checkerframework.common.value.qual.*;

public class EqualToIncomparable {

  void requiresB(@StringVal("b") String s) {}

  void incomparable(@StringVal({"a", "b"}) String x, @StringVal({"b", "c"}) String y) {
    if (x == y) {
      requiresB(x);
      requiresB(y);
    }
  }

  void comparable(@StringVal({"a", "b"}) String x, @StringVal("b") String y) {
    if (x == y) {
      requiresB(x);
      requiresB(y);
    }
  }
}
