// @below-java17-jdk-skip-test

// Test that a case does not refine the target of an assignment in the selector expression if the
// selector expression changes which element the target denotes.

import org.checkerframework.common.value.qual.EnumVal;

public class SwitchRelocatedAssignmentTarget {

  enum E {
    A,
    B
  }

  static E choose(int i) {
    return E.B;
  }

  // The assignment writes `a[0]`, but afterward `a[i]` denotes `a[1]`.
  int relocated(E[] a) {
    int i = 0;
    return switch (a[i] = choose(i = 1)) {
      case A -> 1;
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = a[i];
        yield 2;
      }
    };
  }

  int notRelocated(E[] a, E e) {
    int i = 0;
    return switch (a[i] = e) {
      case A -> 1;
      case B -> {
        @EnumVal("B") E x = a[i];
        yield 2;
      }
    };
  }
}
