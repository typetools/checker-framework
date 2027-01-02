// Test case for a switch whose selector expression is a (nested) assignment.  The Index Checker
// must not crash when refining the parts of the selector expression.

import org.checkerframework.checker.index.qual.NonNegative;

public class SwitchSelectorNestedAssignment {

  void nested(int z) {
    int x;
    int y;
    switch (x = (y = z)) {
      case 1:
        @NonNegative int a = x;
        @NonNegative int b = y;
        @NonNegative int c = z;
        break;
      default:
        break;
    }
  }

  void simple(int z) {
    int x;
    switch (x = z) {
      case 1:
        @NonNegative int a = x;
        @NonNegative int c = z;
        break;
      default:
        break;
    }
  }

  void unrefined(int z) {
    int x;
    switch (x = z) {
      case 1:
        break;
      default:
        // :: error: (assignment)
        @NonNegative int a = x;
        break;
    }
  }
}
