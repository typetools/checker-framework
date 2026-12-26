// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A guard with a side effect precedes a case whose selector expression, such as a literal or a
// binary operation, cannot be stored in a store.  Analysis must not crash.

public class SwitchGuardUninsertableSelector {

  static boolean guard() {
    return false;
  }

  static void literalSelector() {
    switch ("x") {
      case String first when guard() -> {}
      case String last -> {}
    }
  }

  static void binarySelector(String a, String b) {
    switch (a + b) {
      case String first when guard() -> {}
      case String last -> {}
    }
  }
}
