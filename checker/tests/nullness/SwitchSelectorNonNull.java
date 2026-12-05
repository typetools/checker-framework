import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.TerminatesExecution;

// A switch without a `case null` label throws NullPointerException if its selector is null, so the
// selector is non-null after the switch.
public class SwitchSelectorNonNull {

  enum Color {
    RED,
    GREEN
  }

  @NonNull String string(@Nullable String s) {
    // :: error: [switching.nullable]
    switch (s) {
      default:
        break;
    }
    return s;
  }

  @NonNull String stringCase(@Nullable String s) {
    // :: error: [switching.nullable]
    switch (s) {
      case "a":
        return s;
      default:
        return s;
    }
  }

  @NonNull Color enumSelector(@Nullable Color c) {
    // :: error: [switching.nullable]
    switch (c) {
      case RED:
        break;
      default:
        break;
    }
    return c;
  }

  @NonNull Integer boxed(@Nullable Integer i) {
    // :: error: [switching.nullable]
    switch (i) {
      default:
        break;
    }
    return i;
  }

  // The Nullness Checker does not refine the sides of an assignment that is a switch selector, nor
  // the operand of a cast to a boxed primitive.  It refines only the selector's value.  It does
  // refine the operand of a reference cast that is a switch selector.

  @NonNull Integer boxedAssignment(@Nullable Integer i, @Nullable Integer j) {
    // :: error: [switching.nullable]
    switch (i = j) {
      default:
        break;
    }
    // :: error: [dereference.of.nullable]
    i.toString();
    // :: error: [return]
    return j;
  }

  @NonNull Object boxedCast(@Nullable Object o) {
    // :: error: [switching.nullable]
    switch ((Integer) o) {
      default:
        break;
    }
    // :: error: [return]
    return o;
  }

  @NonNull String assignment(@Nullable String s, @Nullable String t) {
    // :: error: [switching.nullable]
    switch (s = t) {
      default:
        break;
    }
    // :: error: [return]
    return s;
  }

  @NonNull Object cast(@Nullable Object o) {
    // :: error: [switching.nullable]
    switch ((String) o) {
      default:
        break;
    }
    return o;
  }

  @NonNull Object nullableCast(@Nullable String s) {
    // :: error: [switching.nullable]
    switch ((@Nullable String) s) {
      default:
        break;
    }
    return s;
  }

  @NonNull Object assignmentOfCast(@Nullable String s, @Nullable Object o) {
    // :: error: [switching.nullable]
    switch (s = (String) o) {
      default:
        break;
    }
    // :: error: [return]
    return o;
  }

  @NonNull Object castOfAssignment(@Nullable Object s, @Nullable Object t) {
    // :: error: [switching.nullable]
    switch ((String) (s = t)) {
      default:
        break;
    }
    // :: error: [dereference.of.nullable]
    s.toString();
    // :: error: [return]
    return t;
  }

  @NonNull Object assignmentOfCastOfAssignment(
      @Nullable String s, @Nullable Object u, @Nullable Object t) {
    // :: error: [switching.nullable]
    switch (s = (String) (u = t)) {
      default:
        break;
    }
    // :: error: [dereference.of.nullable]
    s.toString();
    // :: error: [dereference.of.nullable]
    u.toString();
    // :: error: [return]
    return t;
  }

  void concatenation(@Nullable String s) {
    switch ("a" + s) {
      default:
        break;
    }
  }

  // The NullPointerException is an exceptional exit from the switch, so the selector may be null in
  // the handler.
  void caught(@Nullable String s) {
    try {
      // :: error: [switching.nullable]
      switch (s) {
        default:
          break;
      }
    } catch (NullPointerException e) {
      // :: error: [dereference.of.nullable]
      s.length();
    }
  }

  @TerminatesExecution
  static String stop() {
    throw new Error();
  }

  // The concatenation is unreachable, so it has no abstract value, and so the conditional
  // expression has none either.  The null check of the selector has no value to refine.
  void unreachableOperandInSelector(boolean b, @Nullable String s) {
    // :: error: [switching.nullable]
    switch (b ? stop() + "" : s) {
      default:
        break;
    }
  }
}
