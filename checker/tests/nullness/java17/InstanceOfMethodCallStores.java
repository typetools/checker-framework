// @below-java17-jdk-skip-test

// An instanceof whose operand is a method call does not inherit the facts that hold only when the
// method returns true.

import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class InstanceOfMethodCallStores {

  @Nullable Object f;

  @EnsuresNonNullIf(expression = "f", result = true)
  Boolean fIsNonNull() {
    return f != null;
  }

  void noPattern() {
    if (fIsNonNull() instanceof Boolean) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
  }

  void annotatedType() {
    // :: warning: [instanceof.nonnull.redundant]
    if (fIsNonNull() instanceof @NonNull Boolean) {
      // :: error: [dereference.of.nullable]
      f.toString();
    }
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
