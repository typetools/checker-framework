import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A switch with a `case null` label does not throw NullPointerException if its selector is null, so
// the selector might be null in the `case null` case (including a `case null, default` case) and
// after the switch.
public class SwitchSelectorCaseNull {

  void boxed(@Nullable Integer i) {
    switch (i) {
      case null -> {
        // :: error: [dereference.of.nullable]
        i.toString();
      }
      default -> {}
    }
  }

  void boxedNullDefault(@Nullable Integer i) {
    switch (i) {
      case 1 -> {}
      case null, default -> {
        // :: error: [dereference.of.nullable]
        i.toString();
      }
    }
  }

  @NonNull String string(@Nullable String s) {
    switch (s) {
      case null -> {}
      default -> {}
    }
    // :: error: [return]
    return s;
  }

  @NonNull Integer boxedAfter(@Nullable Integer i) {
    switch (i) {
      case null -> {}
      default -> {}
    }
    // :: error: [return]
    return i;
  }

  // In a statement group, `case null:` falls through into the following case.

  void boxedFallthrough(@Nullable Integer i) {
    switch (i) {
      case null:
      case 1:
        // :: error: [dereference.of.nullable]
        i.toString();
        break;
      default:
        i.toString();
    }
  }

  // In a case other than `case null`, the selector is non-null.

  void boxedNonNullCases(@Nullable Integer i) {
    switch (i) {
      case 1 -> i.toString();
      case null -> {}
      default -> i.toString();
    }
  }

  int boxedSwitchExpression(@Nullable Integer i) {
    return switch (i) {
      case null -> 0;
      default -> i;
    };
  }

  int boxedSwitchExpressionNullCase(@Nullable Integer i) {
    return switch (i) {
      // :: error: [unboxing.of.nullable]
      case null -> i;
      default -> 0;
    };
  }

  String boxedPattern(@Nullable Integer i) {
    return switch (i) {
      case Integer j -> "Integer";
      // :: error: [dereference.of.nullable]
      case null -> i.toString();
    };
  }

  // A switch with a pattern label but no `case null` label unboxes its selector, which throws a
  // NullPointerException if the selector is null.  So, the selector is non-null in every case and
  // after the switch.
  String boxedPatternNoCaseNull(@Nullable Integer i) {
    String s;
    // :: error: [switching.nullable]
    switch (i) {
      case Integer j -> s = i.toString();
    }
    return s + i.toString();
  }

  // The selector's type is a type variable whose bound is a primitive wrapper.

  <T extends @Nullable Integer> String typeVarPattern(T t) {
    return switch (t) {
      case Integer j -> "Integer";
      // :: error: [dereference.of.nullable]
      case null -> t.toString();
    };
  }

  <T extends @Nullable Integer> void typeVar(T t) {
    switch (t) {
      case null -> {
        // :: error: [dereference.of.nullable]
        t.toString();
      }
      default -> {}
    }
  }

  <T extends @Nullable Integer> @NonNull T typeVarAfter(T t) {
    switch (t) {
      case null -> {}
      default -> {}
    }
    // :: error: [return]
    return t;
  }

  <T extends @Nullable Integer> void typeVarNullDefaultAfter(T t) {
    switch (t) {
      case null, default -> {}
    }
    // :: error: [dereference.of.nullable]
    t.toString();
  }

  // A guard can reassign a selector field, by calling a method, after the switch has saved the
  // selector's value.  Then the selector field might be null even though the saved value is not.
  // (A guard cannot assign the field directly; javac forbids it.)

  @Nullable Integer field;

  boolean clearField() {
    field = null;
    return false;
  }

  void guardReassignsSelector() {
    switch (field) {
      case Integer i when clearField() -> {}
      case null -> {}
      default -> {
        // :: error: [dereference.of.nullable]
        field.intValue();
      }
    }
  }

  void stableFieldSelector() {
    switch (field) {
      case null -> {}
      default -> field.intValue();
    }
  }

  // Without a `case null` label, the switch throws NullPointerException if its selector is null, so
  // the selector is non-null after the switch.

  <T extends @Nullable Integer> @NonNull T typeVarNoCaseNull(T t) {
    // :: error: [switching.nullable]
    switch (t) {
      default -> {}
    }
    return t;
  }
}
