// @below-java21-jdk-skip-test

// Test that a case label does not refine a part of an assignment selector that denotes a different
// location after the switch evaluates the selector expression, when an earlier case has a guard
// with
// side effects.

import org.checkerframework.common.value.qual.EnumVal;

public class SwitchSelectorAssignmentRelocatesGuard {

  enum E {
    A,
    B;

    final E other;

    E() {
      other = null;
    }
  }

  E field;

  boolean reset() {
    field = E.A;
    return false;
  }

  // The guard might change `field`, but it cannot change `n` or `n.other`.  The assignment to `n`
  // changes the location that `n.other` denotes.
  void rhsRelocatedByOuterTarget(E n) {
    switch (n = (field = n.other)) {
      case E e when reset() -> {}
      case B -> {
        @EnumVal("B") E x = n;
        // :: error: (assignment)
        @EnumVal("B") E y = n.other;
      }
      case A -> {}
    }
  }

  // The guard might change `field`, so the case refines `n` but not `field`.
  void fieldWrittenByGuard(E n) {
    switch (field = n) {
      case E e when reset() -> {}
      case B -> {
        @EnumVal("B") E x = n;
        // :: error: (assignment)
        @EnumVal("B") E y = field;
      }
      case A -> {}
    }
  }

  static E choose(int ignored) {
    return E.B;
  }

  // Java determines the location `a[i]` before it evaluates `choose(i = 0)`.
  void indexAssignedInRhs(E[] a) {
    int i = 1;
    switch (a[i] = choose(i = 0)) {
      case E e when reset() -> {}
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = a[i];
      }
      case A -> {}
    }
  }
}
