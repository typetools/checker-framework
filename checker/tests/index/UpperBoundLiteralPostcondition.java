// Test case for a conditional postcondition that refines a value whose upper-bound type is an
// exact literal.  The refined type must not be bottom, which would make any array access with the
// value type-check.

import org.checkerframework.checker.index.qual.EnsuresLTLengthOfIf;

public class UpperBoundLiteralPostcondition {
  @EnsuresLTLengthOfIf(expression = "#1", result = true, targetValue = "#2")
  boolean isIndexFor(int i, int[] arr) {
    return i < arr.length;
  }

  void literalConditionalPostcondition(int[] a, int[] b) {
    int x = 3;
    if (isIndexFor(x, a)) {
      // :: error: [array.access.unsafe.high.constant]
      b[x] = 0;
      a[x] = 0;
    }
  }
}
