// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that matching a record pattern, in a case label or in an instanceof, applies all side
// effects of an impure record accessor, not only its effect on the switch selector expression.

import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class RecordAccessorSideEffects {

  // An accessor that has a side effect on a field other than the selector expression.

  static @Nullable Object f;

  record Clearing(int x) implements Shape2 {
    @Override
    public int x() {
      f = null;
      return 0;
    }
  }

  record Throwing(int x) implements Shape2 {
    @Override
    public int x() {
      f = null;
      throw new IllegalStateException();
    }
  }

  sealed interface Shape2 permits Clearing, Throwing {}

  @EnsuresNonNull("RecordAccessorSideEffects.f")
  static boolean initialize() {
    f = "";
    return false;
  }

  void accessorClearsField(Clearing c) {
    f = "";
    switch (c) {
      case Clearing(int x) -> {
        // :: error: [dereference.of.nullable]
        f.hashCode();
      }
    }
  }

  void accessorClearsFieldAfterGuard(Clearing c) {
    switch (c) {
      case Clearing whole when initialize() -> {}
      case Clearing(int x) -> {
        // :: error: [dereference.of.nullable]
        f.hashCode();
      }
    }
  }

  // A record pattern in an instanceof also invokes the accessor.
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

  @MonotonicNonNull Object monotonicOperand;

  // The accessor might reassign the operand, but cannot make a @MonotonicNonNull field null.
  void accessorCannotClearMonotonicOperandInInstanceof() {
    if (monotonicOperand instanceof Clearing(int x)) {
      monotonicOperand.hashCode();
    }
  }

  @Nullable RecordAccessorSideEffects other;

  // The accessor might reassign `other`, so `other.monotonicOperand` might denote a different field
  // after the match.
  void accessorChangesReceiverOfMonotonicOperandInInstanceof(RecordAccessorSideEffects start) {
    other = start;
    if (other.monotonicOperand instanceof Clearing(int x) && other != null) {
      // :: error: [dereference.of.nullable]
      other.monotonicOperand.hashCode();
    }
  }

  // The accessor cannot reassign a local variable, so the operand is non-null after a match.
  void accessorCannotClearLocalOperandInInstanceof(@Nullable Object o) {
    if (o instanceof Clearing(int x)) {
      o.hashCode();
    }
  }

  // The last case of an exhaustive switch throws MatchException if an accessor throws an exception.
  void accessorClearsFieldThenThrowsLastCase(Shape2 s) {
    f = "";
    try {
      switch (s) {
        case Clearing c -> {}
        case Throwing(int x) -> {}
      }
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // A case that is not the last case throws MatchException if an accessor throws an exception.
  void accessorClearsFieldThenThrowsNotLastCase(Shape2 s) {
    f = "";
    try {
      switch (s) {
        case Throwing(int x) -> {}
        default -> {}
      }
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // A case whose record pattern always matches throws MatchException if an accessor throws an
  // exception.
  void accessorClearsFieldThenThrowsAlwaysMatches(Throwing t) {
    f = "";
    try {
      switch (t) {
        case Throwing(int x) -> {}
      }
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // An instanceof throws MatchException if an accessor throws an exception.
  void accessorClearsFieldThenThrowsInInstanceof(Object o) {
    f = "";
    try {
      if (o instanceof Throwing(int x)) {}
    } catch (MatchException e) {
      // :: error: [dereference.of.nullable]
      f.hashCode();
    }
  }

  // An impure accessor might reassign a @MonotonicNonNull selector field, but cannot make it null.

  record Reassigning(int x) implements Shape3 {
    @Override
    public int x() {
      f = null;
      return 0;
    }
  }

  record Other3(int y) implements Shape3 {}

  sealed interface Shape3 permits Reassigning, Other3 {}

  @MonotonicNonNull Shape3 monotonicSelector;

  void monotonicNonNullSelector(Shape3 s) {
    monotonicSelector = s;
    try {
      switch (monotonicSelector) {
        case Reassigning(int x) when x > 0 -> {
          monotonicSelector.hashCode();
        }
        case Reassigning(int x) -> {
          monotonicSelector.hashCode();
        }
        case Other3 o -> {
          monotonicSelector.hashCode();
        }
      }
    } catch (MatchException e) {
      monotonicSelector.hashCode();
    }
    monotonicSelector.hashCode();
  }

  record Inner() {}

  static @Nullable Object state;

  record Resetter(@Nullable Inner inner) {
    // A record pattern invokes this accessor, even if the pattern does not match.
    @Override
    public @Nullable Inner inner() {
      state = null;
      return inner;
    }
  }

  // A record accessor might change a field that is not the selector expression, even if the
  // selector expression is a local variable.
  void impureDeconstructionNonSelectorField(Resetter local) {
    state = new Object();
    switch (local) {
      case Resetter(Inner i) ->
          // :: error: (dereference.of.nullable)
          state.hashCode();
    }
  }

  // The accessor might change a field that is not the selector expression before the switch
  // throws MatchException.
  void impureDeconstructionNonSelectorFieldBeforeMatchException(Resetter local) {
    state = new Object();
    try {
      switch (local) {
        case Resetter(Inner()) -> {}
      }
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      state.hashCode();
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
