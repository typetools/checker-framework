// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a type pattern's binding variable is non-null, even if a guard with a side effect makes
// the value that the case matches unknown.

public class SwitchGuardUnknownMatchedValue {

  static boolean guard() {
    return false;
  }

  static int binarySelector(String a, String b) {
    switch (a + b) {
      case String first when guard() -> {
        return first.length();
      }
      case String last -> {
        return last.length();
      }
    }
  }

  static int literalSelector() {
    switch ("x") {
      case String first when guard() -> {
        return first.length();
      }
      case String last -> {
        return last.length();
      }
    }
  }
}
