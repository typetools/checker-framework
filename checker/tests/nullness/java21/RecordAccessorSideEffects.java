// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that matching a record pattern in an instanceof applies all side effects of an impure record
// accessor.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.Nullable;

public class RecordAccessorSideEffects {

  static @Nullable Object f;

  record Clearing(int x) {
    @Override
    public int x() {
      f = null;
      return 0;
    }
  }

  // A record pattern in an instanceof invokes the accessor.
  void accessorClearsFieldInInstanceof(Object o) {
    f = "";
    if (o instanceof Clearing(int x)) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // The accessor might reassign the operand, a field.  A successful match shows that the value
  // that the instanceof tested is non-null, but not that the field is non-null after the accessor
  // runs.
  void accessorClearsOperandInInstanceof() {
    if (f instanceof Clearing(int x)) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // The accessor cannot reassign a local variable, so the operand is non-null after a match.
  void accessorCannotClearLocalOperandInInstanceof(@Nullable Object o) {
    if (o instanceof Clearing(int x)) {
      o.hashCode();
    }
  }

  static class Node {
    Object g = new Object();
  }

  // Running an accessor does not establish that a field is non-null, even if the field's declared
  // type is @NonNull, because the receiver of the field access might not be initialized.
  void accessorDoesNotInitializeField(@UnknownInitialization Node n, Object o) {
    if (n.g == null) {
      if (o instanceof Clearing(int x)) {
        // :: error: [dereference.of.nullable]
        n.g.hashCode();
      }
    }
  }

  void accessorRetainsNonNullField(@UnknownInitialization Node n, Object o) {
    if (n.g != null) {
      if (o instanceof Clearing(int x)) {
        n.g.hashCode();
      }
    }
  }
}
