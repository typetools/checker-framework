// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a case does not restore a @SameLen fact about the selector expression that the guard of
// an earlier case invalidated.

import org.checkerframework.checker.index.qual.SameLen;

public class SameLenSwitchGuardAssignment {

  String field = "";

  void guardReassigns() {
    String s = this.field;
    switch (s) {
      case String t when (this.field = "long").isEmpty() -> {}
      case "a" -> {
        // :: error: (assignment)
        @SameLen("this.field") String u = s;
      }
      default -> {}
    }
  }

  void guardDoesNotReassign(boolean b) {
    String s = this.field;
    switch (s) {
      case String t when b -> {}
      case "a" -> {
        @SameLen("this.field") String u = s;
      }
      default -> {}
    }
  }
}
