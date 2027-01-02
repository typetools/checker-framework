// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test that a fact that a guard establishes about a method-call selector expression, after the
// guard's side effect, reaches the body of a later case.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

public class GuardRefinesMethodCallSelector {

  sealed interface Shape permits Circle, Square {}

  record Circle(int radius) implements Shape {}

  record Square(int side) implements Shape {}

  static @Nullable Shape selector;

  @Pure
  static @Nullable Shape current() {
    return selector;
  }

  static boolean sideEffect() {
    selector = null;
    return false;
  }

  // The guard's false edge establishes that current() is non-null after the side effect.  The last
  // case's labels are untested.
  void sideEffectThenTest() {
    switch (current()) {
      case null -> {}
      case Square s -> {}
      case Circle c when sideEffect() || current() == null -> {}
      case Circle c -> current().toString();
    }
  }

  // The same, with a last case whose labels are tested.
  void sideEffectThenTestTestedLabels() {
    switch (current()) {
      case null -> {}
      case Circle c when sideEffect() || current() == null -> {}
      case Circle c -> current().toString();
      default -> {}
    }
  }

  // The guard's side effect might change current(), so a fact about current() from before the
  // guard does not hold after it.
  void sideEffectOnly() {
    switch (current()) {
      case null -> {}
      case Square s -> {}
      case Circle c when sideEffect() -> {}
      case Circle c ->
          // :: error: (dereference.of.nullable)
          current().toString();
    }
  }

  // The case label's fact that current() is non-null holds in the guard up to the guard's side
  // effect.
  void factBeforeSideEffect() {
    switch (current()) {
      case null -> {}
      case Circle c when current().hashCode() > 0 && sideEffect() -> {}
      default -> {}
    }
  }

  // A conditional expression in the guard assigns a compiler-generated variable, which cannot
  // change current(), so the case label's fact that current() is non-null holds after it.
  void factAfterConditionalExpression(boolean b) {
    switch (current()) {
      case null -> {}
      case Circle c when (b ? 1 : 2) > 0 && current().hashCode() > 0 && sideEffect() -> {}
      default -> {}
    }
  }

  static class ClearingMarker {
    @Override
    public String toString() {
      // The annotated JDK declares Object.toString() to be side-effect-free.
      // :: error: (purity.assign.field)
      selector = null;
      return "";
    }
  }

  // String concatenation calls marker.toString() before it evaluates its right operand, so the
  // case label's fact that current() is non-null does not hold in the right operand.
  void factAfterStringConversion(ClearingMarker marker) {
    switch (current()) {
      case null -> {}
      // :: error: (dereference.of.nullable)
      case Circle c when (marker + current().toString()).isEmpty() -> {}
      default -> {}
    }
  }

  // The case label's fact that current() is non-null does not hold in the guard after the guard's
  // side effect.
  void factAfterSideEffect() {
    switch (current()) {
      case null -> {}
      // :: error: (dereference.of.nullable)
      case Circle c when sideEffect() || current().hashCode() > 0 -> {}
      default -> {}
    }
  }

  // The case label's fact that current() is non-null does not hold in the body after the guard's
  // side effect, even if the guard used the fact before the side effect.
  void factBeforeSideEffectInBody() {
    switch (current()) {
      case null -> {}
      case Circle c when current().hashCode() > 0 || sideEffect() ->
          // :: error: (dereference.of.nullable)
          current().toString();
      default -> {}
    }
  }

  // This is an unchecked exception because javac does not account for a checked exception that a
  // guard throws:  it reports that the `try` body below never throws the exception.
  static class Boom extends RuntimeException {}

  static boolean clearAndThrow() {
    selector = null;
    throw new Boom();
  }

  // The guard's call might clear the selector before it throws, so the case label's fact that
  // current() is non-null does not hold in the exception handler.
  void factInHandlerAfterThrowingSideEffect() {
    try {
      switch (current()) {
        case null -> {}
        case Circle c when clearAndThrow() -> {}
        default -> {}
      }
    } catch (Boom e) {
      // :: error: (dereference.of.nullable)
      current().hashCode();
    }
  }

  // The same, but the selector is a static field.
  void fieldFactInHandlerAfterThrowingSideEffect() {
    try {
      switch (selector) {
        case null -> {}
        case Circle c when clearAndThrow() -> {}
        default -> {}
      }
    } catch (Boom e) {
      // :: error: (dereference.of.nullable)
      selector.hashCode();
    }
  }

  // The guard's side effect might change current(), which is a branch of the conditional
  // expression.
  void sideEffectOnMethodCallInConditionalSelector(boolean b, Shape other) {
    if (current() == null) {
      return;
    }
    switch (b ? current() : other) {
      case Circle c when sideEffect() -> {}
      default ->
          // :: error: (dereference.of.nullable)
          current().toString();
    }
  }

  static class Holder {
    @Nullable Shape shape;
  }

  static @Nullable Holder holderField;

  @Pure
  static @Nullable Holder holder() {
    return holderField;
  }

  static boolean clearHolder() {
    holderField = null;
    return false;
  }

  // The guard's side effect might change holder(), which the selector expression contains, so a
  // fact about holder() from before the guard does not hold after it.
  void sideEffectOnMethodCallInSelector() {
    if (holder() == null) {
      return;
    }
    switch (holder().shape) {
      case null -> {}
      case Circle c when clearHolder() -> {}
      default ->
          // :: error: (dereference.of.nullable)
          holder().toString();
    }
  }
}
