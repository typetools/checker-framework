import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A guard can change the value of a selector field, and so can a record accessor method that a
// record pattern calls.  A case label is matched against the saved value of the selector, so a case
// label, including `case null`, does not refine the selector field after a guard or a record
// pattern has run.
public class SwitchGuardChangesSelector {

  @Nullable String stringField;

  boolean clear() {
    stringField = null;
    return false;
  }

  void string() {
    switch (stringField) {
      case String s when clear() -> {}
      case null -> {}
      default -> {
        // :: error: [dereference.of.nullable]
        stringField.toString();
      }
    }
  }

  static @Nullable Object staticField;

  record ClearingRecord(Object component) {
    @Override
    public Object component() {
      staticField = null;
      return component;
    }
  }

  void recordPattern() {
    switch (staticField) {
      case ClearingRecord(String s) -> {}
      case null -> {}
      default -> {
        // :: error: [dereference.of.nullable]
        staticField.toString();
      }
    }
  }

  // A record pattern in a guard invokes the record's accessors, which can change the selector field
  // before the case body runs.
  void recordPatternInGuard(Object r) {
    if (staticField == null) {
      return;
    }
    switch (staticField) {
      case Object o when r instanceof ClearingRecord(String s) -> {
        // :: error: [dereference.of.nullable]
        staticField.toString();
      }
      default -> {}
    }
  }

  static class ClearsStaticField {
    ClearsStaticField() {
      staticField = null;
    }

    @Override
    public String toString() {
      // The annotated JDK declares Object.toString() to be side-effect-free.
      // :: error: (purity.assign.field)
      staticField = null;
      return "";
    }
  }

  // A constructor in a guard can change the selector field before the case body runs.
  void constructorInGuard() {
    if (staticField == null) {
      return;
    }
    switch (staticField) {
      // :: warning: [nulltest.redundant]
      case Object o when new ClearsStaticField() != null -> {
        // :: error: [dereference.of.nullable]
        staticField.toString();
      }
      default -> {}
    }
  }

  // String conversion in a guard calls toString(), which can change the selector field before the
  // case body runs.
  void stringConversionInGuard(ClearsStaticField c) {
    if (staticField == null) {
      return;
    }
    switch (staticField) {
      case Object o when ("" + c).isEmpty() -> {
        // :: error: [dereference.of.nullable]
        staticField.toString();
      }
      default -> {}
    }
  }

  void noGuard() {
    switch (stringField) {
      case null -> {}
      default -> stringField.toString();
    }
  }

  // A guard cannot assign a local variable, so a case label refines a local selector.
  void localSelector(@Nullable String local) {
    switch (local) {
      case String s when clear() -> {}
      case null -> {}
      default -> local.toString();
    }
  }

  void assignmentSelectorLocalTarget() {
    @Nullable String saved;
    switch (saved = stringField) {
      case String s when clear() -> {}
      case null -> {}
      default -> {
        // A guard cannot assign `saved`, so a case label refines it, but not `stringField`.
        saved.toString();
        // :: error: [dereference.of.nullable]
        stringField.toString();
      }
    }
  }

  void assignmentSelectorFieldTarget(@Nullable String local) {
    switch (stringField = local) {
      case String s when clear() -> {}
      case null -> {}
      default -> {
        // A guard cannot assign `local`, so a case label refines it, but not `stringField`.
        local.toString();
        // :: error: [dereference.of.nullable]
        stringField.toString();
      }
    }
  }

  // A side effect might assign a @MonotonicNonNull selector field, but cannot make it null.

  @MonotonicNonNull Object monotonicField;

  static class Impure {
    Impure() {
      staticField = null;
    }

    @Override
    public String toString() {
      // The annotated JDK declares Object.toString() to be side-effect-free.
      // :: error: [purity.assign.field]
      staticField = null;
      return "";
    }
  }

  void constructorInGuardMonotonic(Object o) {
    monotonicField = o;
    switch (monotonicField) {
      case Object first when new Impure().hashCode() == 0 -> {}
      case Object last -> monotonicField.toString();
    }
  }

  void stringConversionInGuardMonotonic(Object o, Impure impure) {
    monotonicField = o;
    switch (monotonicField) {
      case Object first when ("" + impure).isEmpty() -> {}
      case Object last -> monotonicField.toString();
    }
  }

  void constructorInGuardNullable(Object o) {
    staticField = o;
    switch (staticField) {
      case Object first when new Impure().hashCode() == 0 -> {}
      case Object last -> {
        // :: error: [dereference.of.nullable]
        staticField.toString();
      }
    }
  }
}
