// Test case for refinement by `==` when the two operands have incomparable types.
// In the then branch, each operand should have the greatest lower bound of the two types.

import org.checkerframework.checker.signature.qual.*;

public class EqualToIncomparable {

  void requiresGlb(@DotSeparatedIdentifiersOrPrimitiveType String s) {}

  void incomparable(@ClassGetName String x, @FullyQualifiedName String y) {
    if (x == y) {
      requiresGlb(x);
      requiresGlb(y);
    }
  }
}
