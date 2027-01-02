// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

import org.checkerframework.dataflow.qual.TerminatesExecution;

// Test that a type pattern's binding variable is non-null after a guard with a side effect, when
// the
// selector expression, such as a binary operation or a literal, has no current value in the store
// to reconcile with the switch temporary variable.
//
// The Nullness Checker does not set `sideEffectsUnrefineAliases`, so a side effect does not remove
// the switch temporary variable from the store, and the matched value is the temporary variable's
// value.  In binarySelector and literalSelector, that value is known.  In
// terminatingOperandSelector, the temporary variable might have no value, so the matched value
// passed to NullnessTransfer.refineCaseLabelBindingVariable might be null.  NullnessTransfer makes
// the binding variable non-null even if the matched value is null.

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

  @TerminatesExecution
  static String fail() {
    throw new Error();
  }

  // One operand of the conditional expression terminates execution, so the switch temporary
  // variable might have no value in the store, and then the matched value is null.  The binding
  // variable is nonetheless non-null, because a type pattern never matches null.
  static int terminatingOperandSelector(boolean b, String s) {
    switch (b ? fail() : s) {
      case String first when guard() -> {
        return first.length();
      }
      case String last -> {
        return last.length();
      }
    }
  }
}
