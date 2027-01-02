// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a case whose type pattern is unconditional for the selector expression's type always
// matches, so control reaches the next case only if the case's guard is false.  A fact that the
// guard establishes when it is false therefore holds in the next case.

import org.checkerframework.checker.nullness.qual.Nullable;

public class UnconditionalPatternCase {

  void sameType(Object o, @Nullable String s) {
    switch (o) {
      case Object first when s == null -> {}
      case Object last -> s.toString();
    }
  }

  void supertype(String o, @Nullable String s) {
    switch (o) {
      case CharSequence first when s == null -> {}
      default -> s.toString();
    }
  }

  // A type pattern that is not unconditional can fail to match, and then the guard does not run.
  void conditional(Object o, @Nullable String s) {
    switch (o) {
      case String first when s == null -> {}
      default ->
          // :: error: (dereference.of.nullable)
          s.toString();
    }
  }
}
