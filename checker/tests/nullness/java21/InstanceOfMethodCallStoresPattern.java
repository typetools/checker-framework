// @below-java21-jdk-skip-test

// An instanceof whose operand is a method call does not inherit the facts that hold only when the
// method returns true.
// This test is Java 21 only because before Java 21 a pattern's type may not be a supertype of the
// operand's type.  The non-pattern cases are in java17/InstanceOfMethodCallStores.java.

import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.Nullable;

public class InstanceOfMethodCallStoresPattern {

  @Nullable Object f;

  @EnsuresNonNullIf(expression = "f", result = true)
  Boolean fIsNonNull() {
    return f != null;
  }

  void bindingPattern() {
    if (fIsNonNull() instanceof Boolean b) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  void elseBranch() {
    if (!(fIsNonNull() instanceof Boolean b)) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }
}
