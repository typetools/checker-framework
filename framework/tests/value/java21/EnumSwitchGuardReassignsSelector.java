// @below-java21-jdk-skip-test

// Test that a case label does not refine a selector expression that a guard might have reassigned.

import org.checkerframework.common.value.qual.EnumVal;

public class EnumSwitchGuardReassignsSelector {

  enum E {
    A,
    B
  }

  E field;

  boolean reset() {
    field = E.A;
    return false;
  }

  void notLastCase(E input) {
    field = input;
    switch (field) {
      case E ignored when reset() -> {}
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = field;
      }
      case A -> {}
    }
  }

  class Mutator {
    @Override
    public String toString() {
      field = E.A;
      return "";
    }
  }

  // String concatenation calls toString(), which might reassign the selector expression.
  void stringConcatenationGuard(E input, Mutator mutator) {
    field = input;
    switch (field) {
      case E ignored when ("" + mutator) == null -> {}
      case B -> {
        // :: error: (assignment)
        @EnumVal("B") E x = field;
      }
      case A -> {}
    }
  }

  // String conversion of a primitive, boxed primitive, or String has no side effect.
  void stringConcatenationNoSideEffects(E input, int i, Integer boxed, String s) {
    field = input;
    switch (field) {
      case E ignored when ("" + i + boxed + s) == null -> {}
      case B -> {
        @EnumVal("B") E x = field;
      }
      case A -> {}
    }
  }
}
