// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a case does not restore a @SameLen fact about the selector expression that the guard of
// an earlier case invalidated.  The guard calls a method that assigns the fields, because Java
// forbids a guard from assigning a field directly.

import org.checkerframework.checker.index.qual.SameLen;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class SameLenSwitchGuardAssignment {

  String field = "";

  String selector = "";

  boolean reassignFields() {
    this.field = "long";
    this.selector = "a";
    return false;
  }

  @SideEffectFree
  boolean noSideEffect() {
    return false;
  }

  void guardReassigns() {
    this.selector = this.field;
    switch (this.selector) {
      case String t when reassignFields() -> {}
      case "a" -> {
        // :: error: (assignment)
        @SameLen("this.field") String u = this.selector;
      }
      default -> {}
    }
  }

  void guardDoesNotReassign() {
    this.selector = this.field;
    switch (this.selector) {
      case String t when noSideEffect() -> {}
      case "a" -> {
        @SameLen("this.field") String u = this.selector;
      }
      default -> {}
    }
  }
}
