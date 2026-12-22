// @below-java17-jdk-skip-test

// Test that a case label does not refine a part of an assignment selector that denotes a
// different location after the switch evaluates the selector expression.

import org.checkerframework.common.value.qual.EnumVal;
import org.checkerframework.common.value.qual.IntVal;

public class SwitchSelectorAssignmentRelocatesTarget {

  enum E {
    A,
    B
  }

  static E choose(int ignored) {
    return E.B;
  }

  // Java determines the location `a[i]`, which is `a[1]`, before it evaluates `choose(i = 0)`.
  // Afterward, `a[i]` is `a[0]`.
  void indexAssignedInRhs(E[] a) {
    int i = 1;
    switch (a[i] = choose(i = 0)) {
      case A -> {}
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = a[i];
      }
    }
  }

  void indexAssignedInRhsNotLastCase(E[] a) {
    int i = 1;
    switch (a[i] = choose(i = 0)) {
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = a[i];
      }
      case A -> {}
    }
  }

  // The location `a[i]` does not change, so the case label refines it.
  void locationUnchanged(E[] a, int i) {
    switch (a[i] = choose(0)) {
      case A -> {}
      case B -> {
        @EnumVal("B") E x = a[i];
      }
    }
  }

  // The assignment to `i` changes the location that `a[i]` denotes.
  void indexAssignedBySelector(int[] a, int i) {
    switch (i = a[i]) {
      case 5 -> {
        @IntVal(5) int x = i;
        // :: error: (assignment)
        @IntVal(5) int y = a[i];
      }
      default -> {}
    }
  }

  // Java determines the location `a[i]` before it evaluates `i = 0`.
  void indexAssignedInRhsOfCompoundAssignment(int[] a) {
    int i = 1;
    switch (a[i] += (i = 0)) {
      case 5 -> {
        // :: error: (assignment)
        @IntVal(5) int x = a[i];
      }
      default -> {}
    }
  }
}
